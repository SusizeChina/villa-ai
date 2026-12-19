package com.villaai.provider;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.audit.AdminAuditController;
import com.villaai.auth.AdminUserRbacController;
import com.villaai.auth.SysUser;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.billing.AdminAnalyticsController;
import com.villaai.billing.BillingService;
import com.villaai.billing.UsageLedger;
import com.villaai.billing.mapper.UsageLedgerMapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.config.AppProperties;
import com.villaai.prompt.AdminPromptController;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.prompt.mapper.PromptTemplateMapper;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import com.villaai.sms.AdminSmsController;
import com.villaai.video.mapper.VideoTaskMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProviderPromptBillingTest {

    @Mock private AiProviderMapper providerMapper;
    @Mock private AiModelMapper modelMapper;
    @Mock private LlmGateway llmGateway;
    @Mock private PromptTemplateMapper templateMapper;
    @Mock private UsageLedgerMapper ledgerMapper;
    @Mock private VideoTaskMapper taskMapper;
    @Mock private SysUserMapper userMapper;

    private AesGcmCrypto crypto;
    private ProviderService providerService;
    private BillingService billingService;
    private PromptTemplateService promptService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getCrypto().setMasterKey("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        crypto = new AesGcmCrypto(props);
        providerService = new ProviderService(providerMapper, modelMapper, crypto, llmGateway, org.mockito.Mockito.mock(LockedProviderInitializer.class));
        billingService = new BillingService(ledgerMapper, taskMapper, userMapper, templateMapper);
        promptService = new PromptTemplateService(templateMapper, modelMapper, providerMapper,
                llmGateway, billingService, new ObjectMapper(), providerService);
    }

    @Test
    void updateProvider_preservesEncryptedKeyWhenBlankAndEncryptsWhenProvided() {
        AiProvider existing = new AiProvider();
        existing.setId(2001L);
        existing.setProviderCode("sub2api");
        existing.setDisplayName("Sub2API");
        existing.setBaseUrl("https://api.sub2api.com/v1");
        String originalEnc = crypto.encrypt("sk-original-key-1111");
        existing.setApiKeyEncrypted(originalEnc);
        existing.setApiKeyMasked("sk-orig••••••1111");
        when(providerMapper.selectById(2001L)).thenReturn(existing);

        // 留空 apiKey 仅修改 baseUrl，原加密密钥必须保留
        ProviderService.ProviderUpsertReq req1 = new ProviderService.ProviderUpsertReq();
        req1.setBaseUrl("https://new.sub2api.com/v1");
        req1.setApiKey("   ");
        providerService.updateProvider(2001L, req1);

        assertEquals("https://new.sub2api.com/v1", existing.getBaseUrl());
        assertEquals(originalEnc, existing.getApiKeyEncrypted());

        // 传入新 apiKey 时自动 AES-256-GCM 加密并脱敏
        ProviderService.ProviderUpsertReq req2 = new ProviderService.ProviderUpsertReq();
        req2.setApiKey("sk-sub2-brandnew-9f2a");
        providerService.updateProvider(2001L, req2);

        assertNotEquals("sk-sub2-brandnew-9f2a", existing.getApiKeyEncrypted());
        assertEquals("sk-sub2-brandnew-9f2a", crypto.decrypt(existing.getApiKeyEncrypted()));
        assertTrue(existing.getApiKeyMasked().endsWith("9f2a"));
    }

    @Test
    void testConnection_returnsRealHttpStatusAndAvailableModelsOn404() {
        AiProvider p = new AiProvider();
        p.setId(2004L);
        p.setProviderCode("sub2api");
        p.setDisplayName("Sub2API");
        p.setProtocol("OPENAI_COMPAT");
        p.setBaseUrl("https://ai.lihq.chat/v1");
        p.setApiKeyEncrypted(crypto.encrypt("sk-test-1234"));
        when(providerMapper.selectById(2004L)).thenReturn(p);
        when(llmGateway.resolveEndpointUrl(any(), eq("claude-sonnet-4-20250514")))
                .thenReturn("https://ai.lihq.chat/v1/chat/completions");
        when(llmGateway.chat(any(), any(), anyString(), anyString()))
                .thenThrow(new LlmApiException(404, "https://ai.lihq.chat/v1/chat/completions",
                        "claude-sonnet-4-20250514", "{\"error\":{\"type\":\"model_not_found\"}}",
                        "HTTP 404（模型 claude-sonnet-4-20250514）：Model not supported in this group", null));
        when(llmGateway.listRemoteModels(any(), isNull())).thenReturn(List.of("gpt-4o", "gpt-5.2"));

        ProviderService.TestProviderReq req = new ProviderService.TestProviderReq();
        req.setModelCode("claude-sonnet-4-20250514");
        Map<String, Object> res = providerService.testConnection(2004L, req);

        assertEquals(false, res.get("ok"));
        assertEquals(404, res.get("httpStatus"));
        assertEquals("claude-sonnet-4-20250514", res.get("modelCode"));
        assertEquals(List.of("gpt-4o", "gpt-5.2"), res.get("availableModels"));
        assertTrue(res.get("message").toString().contains("gpt-4o"));
        assertEquals("FAILED", p.getLastTestStatus());
        assertNotNull(p.getLastTestMessage());
        assertTrue(p.getLastTestMessage().contains("HTTP 404"));
    }

    @Test
    void listPublishedForUser_strictlyStripsSystemPrompt() {
        PromptTemplate tpl = new PromptTemplate();
        tpl.setId(3001L);
        tpl.setTemplateCode("tpl_villa_cost_01");
        tpl.setName("新中式别墅造价科普");
        tpl.setDescription("爆款模板");
        tpl.setEngineType("FFMPEG_MASHUP");
        tpl.setLlmModelId(999L);
        tpl.setSystemPrompt("TOP_SECRET_INTERNAL_SYSTEM_PROMPT");
        tpl.setVariablesSchema("[{\"key\":\"地区\",\"label\":\"地区\"}]");
        tpl.setEstimatedCostCny(new BigDecimal("0.110000"));
        tpl.setStatus("PUBLISHED");
        tpl.setUsageCount(100);

        AiModel model = new AiModel();
        model.setId(2101L);
        model.setDisplayName("DeepSeek-V3");

        when(templateMapper.selectList(any(Wrapper.class))).thenReturn(List.of(tpl));
        model.setProviderId(4L);
        model.setCapability("TEXT_LLM");
        AiProvider ready = new AiProvider();
        ready.setId(4L);
        ready.setApiKeyEncrypted("test");
        when(providerMapper.selectList(any(Wrapper.class))).thenReturn(List.of(ready));
        when(modelMapper.selectList(any(Wrapper.class))).thenReturn(List.of(model));

        List<Map<String, Object>> result = promptService.listPublishedForUser();
        assertEquals(1, result.size());
        assertFalse(result.get(0).containsKey("systemPrompt"), "AC-06: systemPrompt must NEVER be exposed to users");
        assertEquals("DeepSeek-V3", result.get(0).get("modelLabel"));
        assertEquals(2101L, result.get(0).get("llmModelId"));
        tpl.setEngineType("AI_VIDEO_API");
        assertThrows(com.villaai.common.BusinessException.class, () -> promptService.bindForTask(tpl, null, null));
        assertThrows(com.villaai.common.BusinessException.class, () -> promptService.bindForTask(tpl, 999L, null));
    }

    @Test
    void billingRecordAndCsvExport_snapshotsPricesAndIncludesUtf8Bom() {
        AiProvider prov = new AiProvider();
        prov.setId(2002L);
        prov.setProviderCode("deepseek");
        AiModel mod = new AiModel();
        mod.setId(2103L);
        mod.setModelCode("deepseek-chat");
        mod.setInputPriceCny(new BigDecimal("2.000000"));
        mod.setOutputPriceCny(new BigDecimal("8.000000"));
        mod.setDisplayMultiplier(new BigDecimal("1.50"));

        LlmResponse resp = new LlmResponse("{}", 1000, 500, 1500, 420, false);
        UsageLedger saved = billingService.recordLlmUsage(9001L, 1001L, prov, mod, "SCRIPT_LLM", resp);

        ArgumentCaptor<UsageLedger> cap = ArgumentCaptor.forClass(UsageLedger.class);
        verify(ledgerMapper).insert(cap.capture());
        assertEquals(new BigDecimal("0.006000"), saved.getCostCny());
        assertEquals(new BigDecimal("0.009000"), saved.getBilledCny());
        assertEquals(new BigDecimal("2.000000"), cap.getValue().getInputPriceSnapshot());

        // CSV 导出验证 UTF-8 BOM 及逗号转义
        saved.setId(8001L);
        saved.setCreatedAt(LocalDateTime.now());
        SysUser u = new SysUser();
        u.setId(1001L);
        u.setDisplayName("湖南代理,张建国");
        when(ledgerMapper.selectList(any(Wrapper.class))).thenReturn(List.of(saved));
        when(userMapper.selectList(null)).thenReturn(List.of(u));

        String csv = billingService.exportCsvWithBom(7);
        assertTrue(csv.startsWith("\uFEFF"), "CSV must start with UTF-8 BOM for Excel");
        assertTrue(csv.contains("\"湖南代理,张建国\""));
        assertTrue(csv.contains("0.006000"));
    }

    @Test
    void allAdminControllerEndpoints_mustDeclarePreAuthorizeAnnotation() {
        List<Class<?>> adminControllers = List.of(
                AdminProviderController.class,
                AdminPromptController.class,
                AdminAnalyticsController.class,
                AdminUserRbacController.class,
                AdminSmsController.class,
                AdminAuditController.class
        );
        for (Class<?> ctrl : adminControllers) {
            for (Method m : ctrl.getDeclaredMethods()) {
                boolean isEndpoint = m.isAnnotationPresent(GetMapping.class)
                        || m.isAnnotationPresent(PostMapping.class)
                        || m.isAnnotationPresent(PutMapping.class)
                        || m.isAnnotationPresent(DeleteMapping.class);
                if (isEndpoint) {
                    assertTrue(m.isAnnotationPresent(PreAuthorize.class),
                            "Admin endpoint missing @PreAuthorize RBAC guard: " + ctrl.getSimpleName() + "." + m.getName());
                }
            }
        }
    }
}
