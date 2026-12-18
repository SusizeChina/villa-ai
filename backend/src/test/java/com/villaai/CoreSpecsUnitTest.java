package com.villaai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.billing.CostCalculator;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.HmacSigner;
import com.villaai.common.SensitiveMasker;
import com.villaai.config.AppProperties;
import com.villaai.config.JacksonConfig;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.provider.AiModel;
import com.villaai.video.ScriptJsonParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CoreSpecsUnitTest {

    @Test
    void testAes256GcmEncryptDecryptAndMask() {
        AppProperties props = new AppProperties();
        props.getCrypto().setMasterKey("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        AesGcmCrypto crypto = new AesGcmCrypto(props);

        String secret = "sk-sub2-real-secret-key-9f2a";
        String enc1 = crypto.encrypt(secret);
        String enc2 = crypto.encrypt(secret);
        assertNotEquals(secret, enc1);
        assertNotEquals(enc1, enc2, "Random IV must produce distinct ciphertexts");
        assertEquals(secret, crypto.decrypt(enc1));
        assertEquals(secret, crypto.decrypt(enc2));

        String masked = AesGcmCrypto.maskSecret(secret);
        assertTrue(masked.endsWith("9f2a"));
        assertFalse(masked.contains("real-secret"));
    }

    @Test
    void testAuditLogSensitiveMasking() {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> payload = Map.of(
                "displayName", "Sub2API",
                "apiKey", "sk-sub2-topsecret1234569f2a",
                "password", "Admin@123456"
        );
        String maskedJson = SensitiveMasker.toMaskedJson(mapper, payload);
        assertNotNull(maskedJson);
        assertFalse(maskedJson.contains("topsecret"));
        assertFalse(maskedJson.contains("Admin@123456"));
        assertTrue(maskedJson.contains("Sub2API"));
    }

    @Test
    void testBigDecimalTokenAndVideoCostPrecision() {
        // AC-11: input ¥2.0 / 1M, output ¥8.0 / 1M, 1000 in / 500 out => cost = 0.006000
        AiModel llm = new AiModel();
        llm.setInputPriceCny(new BigDecimal("2.000000"));
        llm.setOutputPriceCny(new BigDecimal("8.000000"));
        llm.setDisplayMultiplier(new BigDecimal("1.50"));

        CostCalculator.CostPair llmCost = CostCalculator.calculateTokenCost(llm, 1000, 500);
        assertEquals(new BigDecimal("0.006000"), llmCost.costCny());
        assertEquals(new BigDecimal("0.009000"), llmCost.billedCny());

        AiModel vid = new AiModel();
        vid.setBillingUnit("PER_VIDEO");
        vid.setUnitPriceCny(new BigDecimal("1.500000"));
        vid.setDisplayMultiplier(new BigDecimal("1.20"));
        CostCalculator.CostPair vidCost = CostCalculator.calculateVideoApiCost(vid, new BigDecimal("5"));
        assertEquals(new BigDecimal("1.500000"), vidCost.costCny());
        assertEquals(new BigDecimal("1.800000"), vidCost.billedCny());
    }

    @Test
    void testPromptVariableRenderingAndScriptSanitization() {
        String rendered = PromptTemplateService.renderPrompt(
                "面向{{地区}}的{{户型}}别墅，预算{{造价}}",
                Map.of("地区", "湖南长沙", "户型", "二层 120㎡", "造价", "35万"));
        assertEquals("面向湖南长沙的二层 120㎡别墅，预算35万", rendered);

        String rawLlm = "```json\n{\"douyin_title\":\"全网最低！湖南盖房绝对省钱\",\"hashtags\":[\"农村自建房\"],\"segments\":[{\"text\":\"这是第一划算的新中式\",\"durationSec\":5}]}\n```";
        ScriptJsonParser.ParsedScript parsed = ScriptJsonParser.parse(new ObjectMapper(), rawLlm, Map.of());
        assertFalse(parsed.douyinTitle().contains("全网最低"));
        assertFalse(parsed.douyinTitle().contains("绝对"));
        assertEquals("#农村自建房", parsed.hashtags().get(0));
        assertFalse(parsed.fullSpokenText().contains("第一"));
    }

    @Test
    void testSnowflakeLongSerializedAsString() throws Exception {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfig().snowflakeLongToStringCustomizer().customize(builder);
        ObjectMapper mapper = builder.build();

        long snowflake = 1912345678901234567L;
        String json = mapper.writeValueAsString(Map.of("id", snowflake));
        assertEquals("{\"id\":\"1912345678901234567\"}", json);
    }

    @Test
    void testHmacSignedTempUrlVerification() {
        AppProperties props = new AppProperties();
        props.getCrypto().setFileSignSecret("test-hmac-secret-2026");
        HmacSigner signer = new HmacSigner(props);
        String sig = signer.sign("temp:1001:1999999999");
        assertTrue(signer.verify("temp:1001:1999999999", sig));
        assertFalse(signer.verify("temp:1002:1999999999", sig));
    }

    @Test
    void testMapperScanCoversAllRootAndSubpackageMappers() {
        org.mybatis.spring.annotation.MapperScan scan =
                VillaAiApplication.class.getAnnotation(org.mybatis.spring.annotation.MapperScan.class);
        assertNotNull(scan, "VillaAiApplication must declare @MapperScan");
        boolean coversRoot = java.util.Arrays.asList(scan.basePackages()).contains("com.villaai")
                || java.util.Arrays.asList(scan.value()).contains("com.villaai");
        assertTrue(coversRoot, "@MapperScan must scan com.villaai root so feature-root Mappers are never missed");
        assertEquals(org.apache.ibatis.annotations.Mapper.class, scan.annotationClass());
    }
}
