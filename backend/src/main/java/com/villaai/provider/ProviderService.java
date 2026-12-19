package com.villaai.provider;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderService {
    private final AiProviderMapper providerMapper;
    private final AiModelMapper modelMapper;
    private final AesGcmCrypto crypto;
    private final LlmGateway llmGateway;
    private final LockedProviderInitializer mode;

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
            m.put("lastTestMessage", p.getLastTestMessage());
            m.put("lastTestedAt", p.getLastTestedAt());
            m.put("models", allModels.stream().filter(mod -> p.getId().equals(mod.getProviderId())).toList());
            return m;
        }).toList();
    }

    /**
     * 供普通用户工作台选择的可用模型列表（仅返回已启用且所属厂商已启用并已配置 API Key 的模型，严禁暴露密钥）。
     */
    public List<Map<String, Object>> listAvailableModelsForStudio() {
        List<AiProvider> providers = providerMapper.selectList(
                new LambdaQueryWrapper<AiProvider>()
                        .eq(AiProvider::getEnabled, 1)
                        .orderByAsc(AiProvider::getSortOrder, AiProvider::getId));
        Map<Long, AiProvider> readyProviderMap = new LinkedHashMap<>();
        for (AiProvider p : providers) {
            if (mode.isLocked() && !"sub2api".equals(p.getProviderCode())) continue;
            if (p.getApiKeyEncrypted() != null && !p.getApiKeyEncrypted().isBlank()) {
                readyProviderMap.put(p.getId(), p);
            }
        }
        if (readyProviderMap.isEmpty()) {
            return List.of();
        }
        List<AiModel> models = modelMapper.selectList(
                new LambdaQueryWrapper<AiModel>()
                        .eq(AiModel::getEnabled, 1)
                        .in(AiModel::getProviderId, readyProviderMap.keySet())
                        .orderByAsc(AiModel::getProviderId, AiModel::getId));
        return models.stream().filter(mod -> !"VIDEO_GEN".equals(mod.getCapability()) ||
                (nvl(mod.getUnitPriceCny()).signum() > 0 && nvl(mod.getDisplayMultiplier()).signum() > 0
                && ("PER_VIDEO".equals(mod.getBillingUnit()) || "PER_SECOND".equals(mod.getBillingUnit())))).map(mod -> {
            AiProvider p = readyProviderMap.get(mod.getProviderId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", mod.getId());
            item.put("modelCode", mod.getModelCode());
            item.put("displayName", mod.getDisplayName());
            item.put("capability", mod.getCapability());
            item.put("billingUnit", mod.getBillingUnit());
            if ("VIDEO_GEN".equals(mod.getCapability())) {
                item.put("clipBilledCny", com.villaai.billing.CostCalculator.calculateVideoApiCost(mod, BigDecimal.valueOf(5)).billedCny());
            }
            item.put("providerName", p != null ? p.getDisplayName() : "");
            item.put("providerCode", p != null ? p.getProviderCode() : "");
            return item;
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
        List<AiModel> existingList = modelMapper.selectList(
                new LambdaQueryWrapper<AiModel>().eq(AiModel::getProviderId, providerId));
        java.util.Set<String> keepCodes = models.stream()
                .map(m -> m.getModelCode() != null ? m.getModelCode().trim() : "")
                .filter(s -> !s.isBlank())
                .collect(java.util.stream.Collectors.toSet());

        // 将前端已移除的模型设为停用（避免破坏已有模板的外键引用）
        for (AiModel old : existingList) {
            if (!keepCodes.contains(old.getModelCode()) && old.getEnabled() != null && old.getEnabled() == 1) {
                old.setEnabled(0);
                modelMapper.updateById(old);
            }
        }

        for (ModelItemReq item : models) {
            if (item.getModelCode() == null || item.getModelCode().isBlank()) continue;
            AiModel existing = item.getId() != null ? modelMapper.selectById(item.getId()) :
                    modelMapper.selectOne(new LambdaQueryWrapper<AiModel>()
                            .eq(AiModel::getProviderId, providerId)
                            .eq(AiModel::getModelCode, item.getModelCode().trim()));
            if (existing == null) {
                AiModel m = new AiModel();
                m.setProviderId(providerId);
                m.setModelCode(item.getModelCode().trim());
                m.setDisplayName(item.getDisplayName() != null ? item.getDisplayName() : item.getModelCode().trim());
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
        return testConnection(providerId, null);
    }

    public Map<String, Object> testConnection(Long providerId, TestProviderReq req) {
        AiProvider p = providerMapper.selectById(providerId);
        if (p == null) throw BusinessException.notFound("API 厂商不存在");

        // 支持直接测试界面当前填写但尚未保存的 baseUrl / protocol / apiKey
        AiProvider probeTarget = new AiProvider();
        probeTarget.setId(p.getId());
        probeTarget.setProviderCode(p.getProviderCode());
        probeTarget.setDisplayName(p.getDisplayName());
        probeTarget.setProtocol(req != null && req.getProtocol() != null && !req.getProtocol().isBlank()
                ? req.getProtocol().trim() : p.getProtocol());
        probeTarget.setBaseUrl(req != null && req.getBaseUrl() != null && !req.getBaseUrl().isBlank()
                ? req.getBaseUrl().trim() : p.getBaseUrl());
        probeTarget.setApiKeyEncrypted(p.getApiKeyEncrypted());

        String rawKeyOverride = (req != null && req.getApiKey() != null && !req.getApiKey().isBlank())
                ? req.getApiKey().trim() : null;

        String testModelCode = (req != null && req.getModelCode() != null && !req.getModelCode().isBlank())
                ? req.getModelCode().trim() : null;
        if (testModelCode == null) {
            AiModel textModel = modelMapper.selectOne(new LambdaQueryWrapper<AiModel>()
                    .eq(AiModel::getProviderId, providerId)
                    .eq(AiModel::getCapability, "TEXT_LLM")
                    .eq(AiModel::getEnabled, 1)
                    .orderByAsc(AiModel::getId)
                    .last("LIMIT 1"));
            if (textModel != null) {
                testModelCode = textModel.getModelCode();
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        if (testModelCode == null) {
            res.put("ok", false);
            res.put("httpStatus", 400);
            res.put("message", "该厂商下暂无启用的文本对话模型用于测通，请先添加一个模型 ID");
            return res;
        }

        String targetUrl = llmGateway.resolveEndpointUrl(probeTarget, testModelCode);
        log.info("Testing AI provider connection [provider={}, protocol={}, url={}, model={}]",
                probeTarget.getProviderCode(), probeTarget.getProtocol(), targetUrl, testModelCode);

        try {
            LlmResponse llm;
            if (rawKeyOverride != null) {
                llm = llmGateway.chatWithRawKey(probeTarget, rawKeyOverride, testModelCode,
                        "You are a health check responder.", "Reply with OK");
            } else {
                AiModel m = new AiModel();
                m.setModelCode(testModelCode);
                llm = llmGateway.chat(probeTarget, m, "You are a health check responder.", "Reply with OK");
            }

            String okMsg = "连通性测试通过 · 模型 " + testModelCode + " · HTTP 200 · 延迟 " + llm.latencyMs() + "ms";
            log.info("AI provider test PASSED [provider={}, model={}, latency={}ms]",
                    probeTarget.getProviderCode(), testModelCode, llm.latencyMs());

            p.setLastTestStatus("SUCCESS");
            p.setLastTestLatency(llm.latencyMs());
            p.setLastTestMessage(okMsg);
            p.setLastTestedAt(LocalDateTime.now());
            providerMapper.updateById(p);

            res.put("ok", true);
            res.put("httpStatus", 200);
            res.put("latencyMs", llm.latencyMs());
            res.put("modelCode", testModelCode);
            res.put("targetUrl", targetUrl);
            res.put("message", okMsg);
        } catch (Exception e) {
            int status = (e instanceof LlmApiException lae) ? lae.getUpstreamStatus() : 500;
            String errMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            List<String> availableModels = List.of();

            boolean looksLikeModelMismatch = status == 404
                    || errMsg.toLowerCase().contains("model_not_found")
                    || errMsg.toLowerCase().contains("not supported")
                    || errMsg.toLowerCase().contains("does not exist");
            if (looksLikeModelMismatch) {
                try {
                    availableModels = llmGateway.listRemoteModels(probeTarget, rawKeyOverride);
                } catch (Exception ignored) {
                }
            }

            StringBuilder fullMsg = new StringBuilder("连接失败（").append(errMsg).append("）");
            if (!availableModels.isEmpty()) {
                List<String> preview = availableModels.size() > 8 ? availableModels.subList(0, 8) : availableModels;
                fullMsg.append("。当前 Key 可用模型：").append(String.join("、", preview));
                if (availableModels.size() > 8) {
                    fullMsg.append(" 等共 ").append(availableModels.size()).append(" 个");
                }
            }

            log.warn("AI provider test FAILED [provider={}, protocol={}, url={}, model={}, httpStatus={}]: {}",
                    probeTarget.getProviderCode(), probeTarget.getProtocol(), targetUrl, testModelCode, status, fullMsg);

            String persistedMsg = fullMsg.length() > 480 ? fullMsg.substring(0, 480) : fullMsg.toString();
            p.setLastTestStatus("FAILED");
            p.setLastTestLatency(null);
            p.setLastTestMessage(persistedMsg);
            p.setLastTestedAt(LocalDateTime.now());
            providerMapper.updateById(p);

            res.put("ok", false);
            res.put("httpStatus", status);
            res.put("modelCode", testModelCode);
            res.put("targetUrl", targetUrl);
            res.put("availableModels", availableModels);
            res.put("message", fullMsg.toString());
        }
        return res;
    }

    public List<String> listRemoteModels(Long providerId) {
        AiProvider p = providerMapper.selectById(providerId);
        if (p == null) throw BusinessException.notFound("API 厂商不存在");
        return llmGateway.listRemoteModels(p, null);
    }

    /**
     * 支持新建或编辑未保存前，直接凭表单中的 baseUrl + protocol + apiKey（或已有 providerId 的加密 Key）
     * 查询上游 /models 接口返回当前可用的全部模型 ID。
     */
    public List<String> probeRemoteModels(RemoteModelsReq req) {
        AiProvider target = new AiProvider();
        if (req.getProviderId() != null) {
            AiProvider existing = providerMapper.selectById(req.getProviderId());
            if (existing == null) throw BusinessException.notFound("API 厂商不存在");
            target.setId(existing.getId());
            target.setProviderCode(existing.getProviderCode());
            target.setDisplayName(existing.getDisplayName());
            target.setProtocol(existing.getProtocol());
            target.setBaseUrl(existing.getBaseUrl());
            target.setApiKeyEncrypted(existing.getApiKeyEncrypted());
        } else {
            target.setProviderCode("custom_probe");
            target.setDisplayName("自定义接口");
        }
        if (req.getProtocol() != null && !req.getProtocol().isBlank()) {
            target.setProtocol(req.getProtocol().trim());
        }
        if (req.getBaseUrl() != null && !req.getBaseUrl().isBlank()) {
            target.setBaseUrl(req.getBaseUrl().trim());
        }
        if (target.getBaseUrl() == null || target.getBaseUrl().isBlank()) {
            throw new BusinessException("请先填写接口 Base URL");
        }
        String rawKey = (req.getApiKey() != null && !req.getApiKey().isBlank()) ? req.getApiKey().trim() : null;
        log.info("Probing remote models [provider={}, protocol={}, baseUrl={}]",
                target.getProviderCode(), target.getProtocol(), target.getBaseUrl());
        return llmGateway.listRemoteModels(target, rawKey);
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
    public static class TestProviderReq {
        private String modelCode;
        private String baseUrl;
        private String protocol;
        private String apiKey;
    }

    @Data
    public static class RemoteModelsReq {
        private Long providerId;
        private String baseUrl;
        private String protocol;
        private String apiKey;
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
