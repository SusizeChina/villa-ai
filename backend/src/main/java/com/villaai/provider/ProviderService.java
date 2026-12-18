package com.villaai.provider;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProviderService {
    private final AiProviderMapper providerMapper;
    private final AiModelMapper modelMapper;
    private final AesGcmCrypto crypto;
    private final LlmGateway llmGateway;

    public List<Map<String, Object>> listAllWithModels() {
        List<AiProvider> providers = providerMapper.selectList(
                new LambdaQueryWrapper<AiProvider>().orderByAsc(AiProvider::getSortOrder, AiProvider::getId));
        List<AiModel> allModels = modelMapper.selectList(
                new LambdaQueryWrapper<AiModel>().orderByAsc(AiModel::getId));

        return providers.stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("providerCode", p.getProviderCode());
            m.put("displayName", p.getDisplayName());
            m.put("category", p.getCategory());
            m.put("protocol", p.getProtocol());
            m.put("baseUrl", p.getBaseUrl());
            m.put("hasApiKey", p.getApiKeyEncrypted() != null && !p.getApiKeyEncrypted().isBlank());
            m.put("apiKeyMasked", p.getApiKeyMasked() != null ? p.getApiKeyMasked() : "");
            m.put("applyKeyUrl", p.getApplyKeyUrl());
            m.put("enabled", p.getEnabled() != null && p.getEnabled() == 1);
            m.put("lastTestStatus", p.getLastTestStatus());
            m.put("lastTestLatency", p.getLastTestLatency());
            m.put("lastTestedAt", p.getLastTestedAt());
            m.put("models", allModels.stream().filter(mod -> p.getId().equals(mod.getProviderId())).toList());
            return m;
        }).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public AiProvider createProvider(ProviderUpsertReq req) {
        AiProvider p = new AiProvider();
        String code = (req.getProviderCode() == null || req.getProviderCode().isBlank())
                ? "custom_" + UUID.randomUUID().toString().substring(0, 8)
                : req.getProviderCode().trim().toLowerCase();
        p.setProviderCode(code);
        p.setDisplayName(req.getDisplayName().trim());
        p.setCategory(req.getCategory() != null ? req.getCategory() : "CUSTOM");
        p.setProtocol(req.getProtocol() != null ? req.getProtocol() : "OPENAI_COMPAT");
        p.setBaseUrl(req.getBaseUrl().trim());
        p.setApplyKeyUrl(req.getApplyKeyUrl() != null ? req.getApplyKeyUrl().trim() : "https://sub2api.com");
        p.setEnabled(Boolean.TRUE.equals(req.getEnabled()) ? 1 : 0);
        p.setSortOrder(99);
        if (req.getApiKey() != null && !req.getApiKey().isBlank()) {
            p.setApiKeyEncrypted(crypto.encrypt(req.getApiKey().trim()));
            p.setApiKeyMasked(AesGcmCrypto.maskSecret(req.getApiKey().trim()));
        }
        providerMapper.insert(p);
        syncModels(p.getId(), req.getModels());
        return p;
    }

    @Transactional(rollbackFor = Exception.class)
    public AiProvider updateProvider(Long providerId, ProviderUpsertReq req) {
        AiProvider p = providerMapper.selectById(providerId);
        if (p == null) throw BusinessException.notFound("API 厂商不存在");

        if (req.getDisplayName() != null) p.setDisplayName(req.getDisplayName().trim());
        if (req.getProtocol() != null) p.setProtocol(req.getProtocol());
        if (req.getBaseUrl() != null) p.setBaseUrl(req.getBaseUrl().trim());
        if (req.getApplyKeyUrl() != null) p.setApplyKeyUrl(req.getApplyKeyUrl().trim());
        if (req.getEnabled() != null) p.setEnabled(Boolean.TRUE.equals(req.getEnabled()) ? 1 : 0);
        if (req.getApiKey() != null && !req.getApiKey().isBlank()) {
            p.setApiKeyEncrypted(crypto.encrypt(req.getApiKey().trim()));
            p.setApiKeyMasked(AesGcmCrypto.maskSecret(req.getApiKey().trim()));
        }
        providerMapper.updateById(p);
        if (req.getModels() != null) {
            syncModels(providerId, req.getModels());
        }
        return p;
    }

    private void syncModels(Long providerId, List<ModelItemReq> models) {
        if (models == null) return;
        for (ModelItemReq item : models) {
            AiModel existing = item.getId() != null ? modelMapper.selectById(item.getId()) :
                    modelMapper.selectOne(new LambdaQueryWrapper<AiModel>()
                            .eq(AiModel::getProviderId, providerId)
                            .eq(AiModel::getModelCode, item.getModelCode()));
            if (existing == null) {
                AiModel m = new AiModel();
                m.setProviderId(providerId);
                m.setModelCode(item.getModelCode().trim());
                m.setDisplayName(item.getDisplayName() != null ? item.getDisplayName() : item.getModelCode());
                m.setCapability(item.getCapability() != null ? item.getCapability() : "TEXT_LLM");
                m.setBillingUnit(item.getBillingUnit() != null ? item.getBillingUnit() : "PER_1M_TOKENS");
                m.setInputPriceCny(nvl(item.getInputPriceCny()));
                m.setOutputPriceCny(nvl(item.getOutputPriceCny()));
                m.setUnitPriceCny(nvl(item.getUnitPriceCny()));
                m.setDisplayMultiplier(item.getDisplayMultiplier() != null ? item.getDisplayMultiplier() : BigDecimal.ONE);
                m.setEnabled(Boolean.FALSE.equals(item.getEnabled()) ? 0 : 1);
                modelMapper.insert(m);
            } else {
                existing.setModelCode(item.getModelCode().trim());
                if (item.getDisplayName() != null) existing.setDisplayName(item.getDisplayName());
                if (item.getCapability() != null) existing.setCapability(item.getCapability());
                if (item.getBillingUnit() != null) existing.setBillingUnit(item.getBillingUnit());
                if (item.getInputPriceCny() != null) existing.setInputPriceCny(item.getInputPriceCny());
                if (item.getOutputPriceCny() != null) existing.setOutputPriceCny(item.getOutputPriceCny());
                if (item.getUnitPriceCny() != null) existing.setUnitPriceCny(item.getUnitPriceCny());
                if (item.getDisplayMultiplier() != null) existing.setDisplayMultiplier(item.getDisplayMultiplier());
                if (item.getEnabled() != null) existing.setEnabled(item.getEnabled() ? 1 : 0);
                modelMapper.updateById(existing);
            }
        }
    }

    public Map<String, Object> testConnection(Long providerId) {
        AiProvider p = providerMapper.selectById(providerId);
        if (p == null) throw BusinessException.notFound("API 厂商不存在");
        AiModel textModel = modelMapper.selectOne(new LambdaQueryWrapper<AiModel>()
                .eq(AiModel::getProviderId, providerId)
                .eq(AiModel::getCapability, "TEXT_LLM")
                .eq(AiModel::getEnabled, 1)
                .last("LIMIT 1"));

        Map<String, Object> res = new LinkedHashMap<>();
        if (textModel == null) {
            res.put("ok", false);
            res.put("message", "该厂商下暂无启用的文本对话模型用于测通");
            return res;
        }
        try {
            LlmResponse llm = llmGateway.chat(p, textModel, "You are a health check responder.", "Reply with OK");
            p.setLastTestStatus("SUCCESS");
            p.setLastTestLatency(llm.latencyMs());
            p.setLastTestedAt(LocalDateTime.now());
            providerMapper.updateById(p);

            res.put("ok", true);
            res.put("httpStatus", 200);
            res.put("latencyMs", llm.latencyMs());
            res.put("modelCode", textModel.getModelCode());
            res.put("message", "连通性测试通过 · HTTP 200 · 首字延迟 " + llm.latencyMs() + "ms");
        } catch (Exception e) {
            p.setLastTestStatus("FAILED");
            p.setLastTestedAt(LocalDateTime.now());
            providerMapper.updateById(p);

            res.put("ok", false);
            res.put("httpStatus", 500);
            res.put("message", "连接失败：" + e.getMessage());
        }
        return res;
    }

    private BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    @Data
    public static class ProviderUpsertReq {
        private String providerCode;
        private String displayName;
        private String category;
        private String protocol;
        private String baseUrl;
        private String apiKey;
        private String applyKeyUrl;
        private Boolean enabled;
        private List<ModelItemReq> models;
    }

    @Data
    public static class ModelItemReq {
        private Long id;
        private String modelCode;
        private String displayName;
        private String capability;
        private String billingUnit;
        private BigDecimal inputPriceCny;
        private BigDecimal outputPriceCny;
        private BigDecimal unitPriceCny;
        private BigDecimal displayMultiplier;
        private Boolean enabled;
    }
}
