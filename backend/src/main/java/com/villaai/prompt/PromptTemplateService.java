package com.villaai.prompt;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.billing.BillingService;
import com.villaai.billing.UsageLedger;
import com.villaai.common.BusinessException;
import com.villaai.prompt.mapper.PromptTemplateMapper;
import com.villaai.provider.AiModel;
import com.villaai.provider.ProviderService;
import com.villaai.provider.AiProvider;
import com.villaai.provider.LlmGateway;
import com.villaai.provider.LlmResponse;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class PromptTemplateService {
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{\\s*([^{}\\s]+)\\s*}}");
    private final PromptTemplateMapper templateMapper;
    private final AiModelMapper modelMapper;
    private final AiProviderMapper providerMapper;
    private final LlmGateway llmGateway;
    private final BillingService billingService;
    private final ObjectMapper objectMapper;

    private final ProviderService providerService;

    private record Choices(List<Map<String, Object>> models) {
        Long resolve(String capability, Long saved, Long requested) {
            Long first = null;
            for (var option : models) {
                if (!capability.equals(option.get("capability"))) continue;
                Long id = (Long) option.get("id");
                if (id.equals(requested != null ? requested : saved)) return id;
                if (first == null) first = id;
            }
            if (requested != null) throw new BusinessException("所选模型不可用，请刷新模型列表");
            return first;
        }

        void bind(PromptTemplate t, Long text, Long video, boolean required) {
            t.setLlmModelId(resolve("TEXT_LLM", t.getLlmModelId(), text));
            boolean needsVideo = "AI_VIDEO_API".equals(t.getEngineType());
            t.setVideoModelId(needsVideo ? resolve("VIDEO_GEN", t.getVideoModelId(), video) : null);
            if (required && t.getLlmModelId() == null) throw new BusinessException("暂无可用文案模型");
            if (required && needsVideo && t.getVideoModelId() == null) throw new BusinessException("暂无可用图生视频模型");
        }

        String label(Long id) {
            return models.stream().filter(m -> m.get("id").equals(id))
                    .map(m -> java.util.Objects.toString(m.get("displayName"), ""))
                    .findFirst().orElse("暂无可用模型");
        }
    }

    private Choices choices() { return new Choices(providerService.listAvailableModelsForStudio()); }

    public void bindForTask(PromptTemplate t, Long text, Long video) {
        choices().bind(t, text, video, true);
    }

    /** 仅修改本次任务使用的模板副本。用户明确选择合成时不发起视频模型请求。 */
    public BigDecimal planVideo(PromptTemplate t, Long text, Long video, boolean local, int clips) {
        Choices options = choices();
        options.bind(t, text, local ? null : video, false);
        if (t.getLlmModelId() == null) throw new BusinessException("暂无可用文案模型");
        if (local || t.getVideoModelId() == null) {
            t.setVideoModelId(null);
            t.setEngineType("FFMPEG_MASHUP");
            return BigDecimal.ZERO;
        }
        BigDecimal perClip = options.models().stream().filter(m -> t.getVideoModelId().equals(m.get("id")))
                .map(m -> (BigDecimal) m.get("clipBilledCny")).findFirst().orElseThrow();
        if (perClip.signum() < 0) throw new BusinessException("视频模型价格异常");
        return perClip.multiply(BigDecimal.valueOf(clips));
    }

    public List<PromptTemplate> listAllForAdmin() {
        var list = templateMapper.selectList(new LambdaQueryWrapper<PromptTemplate>()
                .orderByDesc(PromptTemplate::getUsageCount, PromptTemplate::getUpdatedAt).orderByAsc(PromptTemplate::getId));
        var available = choices();
        list.forEach(t -> available.bind(t, null, null, false));
        return list;
    }

    /**
     * 面向普通用户端：严格剔除底层 systemPrompt 字段，只返回卡片标题、描述、变量表单、引擎与预估费用。
     */
    public List<Map<String, Object>> listPublishedForUser() {
        List<PromptTemplate> list = templateMapper.selectList(new LambdaQueryWrapper<PromptTemplate>()
                .eq(PromptTemplate::getStatus, "PUBLISHED")
                .orderByDesc(PromptTemplate::getUsageCount).orderByAsc(PromptTemplate::getId));
        var available = choices();
        return list.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("templateCode", t.getTemplateCode());
            m.put("name", t.getName());
            m.put("description", t.getDescription());
            m.put("engineType", t.getEngineType());
            available.bind(t, null, null, false);
            m.put("llmModelId", t.getLlmModelId());
            m.put("videoModelId", t.getVideoModelId());
            m.put("modelLabel", available.label(t.getVideoModelId() != null ? t.getVideoModelId() : t.getLlmModelId()));
            m.put("estimatedCostCny", t.getEstimatedCostCny());
            m.put("usageCount", t.getUsageCount());
            try {
                m.put("variablesSchema", objectMapper.readTree(t.getVariablesSchema()));
            } catch (Exception e) {
                m.put("variablesSchema", List.of());
            }
            return m;
        }).toList();
    }

    public PromptTemplate create(PromptUpsertReq req, Long creatorId) {
        PromptTemplate t = new PromptTemplate();
        t.setTemplateCode("tpl_" + UUID.randomUUID().toString().substring(0, 8));
        applyReq(t, req);
        t.setUsageCount(0);
        t.setCreatedBy(creatorId);
        templateMapper.insert(t);
        return t;
    }

    public PromptTemplate update(Long templateId, PromptUpsertReq req) {
        PromptTemplate t = templateMapper.selectById(templateId);
        if (t == null) throw BusinessException.notFound("提示词模板不存在");
        applyReq(t, req);
        templateMapper.updateById(t);
        return t;
    }

    public void delete(Long templateId) {
        templateMapper.deleteById(templateId);
    }

    private void applyReq(PromptTemplate t, PromptUpsertReq req) {
        if (req.getName() != null) t.setName(req.getName().trim());
        if (req.getDescription() != null) t.setDescription(req.getDescription().trim());
        if (req.getEngineType() != null) t.setEngineType(req.getEngineType());
        choices().bind(t, req.getLlmModelId(), req.getVideoModelId(), false);
        if (t.getLlmModelId() == null) throw new BusinessException("暂无可用文案模型");
        if (req.getTtsVoiceCode() != null) t.setTtsVoiceCode(req.getTtsVoiceCode());
        if (req.getSystemPrompt() != null) t.setSystemPrompt(req.getSystemPrompt());
        if (req.getEstimatedCostCny() != null) t.setEstimatedCostCny(req.getEstimatedCostCny());
        if (req.getStatus() != null) t.setStatus(req.getStatus());
        try {
            if (req.getVariablesSchema() != null) {
                t.setVariablesSchema(objectMapper.writeValueAsString(req.getVariablesSchema()));
            } else if (t.getVariablesSchema() == null) {
                t.setVariablesSchema("[]");
            }
            if (req.getRenderConfig() != null) {
                t.setRenderConfigJson(objectMapper.writeValueAsString(req.getRenderConfig()));
            } else if (t.getRenderConfigJson() == null) {
                t.setRenderConfigJson("{\"width\":1080,\"height\":1920,\"fps\":30,\"dedupDefault\":true}");
            }
        } catch (Exception e) {
            throw new BusinessException("模板 JSON 配置解析失败");
        }
    }

    public static String renderPrompt(String rawPrompt, Map<String, String> variables) {
        if (rawPrompt == null) return "";
        Map<String, String> safeVars = variables == null ? Map.of() : variables;
        Matcher m = VAR_PATTERN.matcher(rawPrompt);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            String val = safeVars.getOrDefault(key, "通用");
            m.appendReplacement(sb, Matcher.quoteReplacement(val == null || val.isBlank() ? "通用" : val));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public Map<String, Object> dryRun(Long templateId, Map<String, String> variables, Long operatorId, Long llmModelId) {
        PromptTemplate tpl = templateMapper.selectById(templateId);
        if (tpl == null) throw BusinessException.notFound("提示词模板不存在");
        Long id = choices().resolve("TEXT_LLM", tpl.getLlmModelId(), llmModelId);
        AiModel model = id == null ? null : modelMapper.selectById(id);
        if (model == null) throw new BusinessException("模板未绑定有效的文案大模型");
        AiProvider provider = providerMapper.selectById(model.getProviderId());
        if (provider == null) throw new BusinessException("关联 API 厂商不存在");

        String rendered = com.villaai.video.ArchitecturalStyle.script(renderPrompt(tpl.getSystemPrompt(), variables));
        LlmResponse resp = llmGateway.chat(provider, model, rendered,
                "请严格按以上要求输出 1 套乡村别墅抖音短视频 JSON 脚本，不要包含多余解释。");
        UsageLedger ledger = billingService.recordLlmUsage(0L, operatorId, provider, model, "SCRIPT_LLM", resp);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("renderedPrompt", rendered);
        out.put("output", resp.content());
        out.put("promptTokens", resp.promptTokens());
        out.put("completionTokens", resp.completionTokens());
        out.put("totalTokens", resp.totalTokens());
        out.put("latencyMs", resp.latencyMs());
        out.put("costCny", ledger.getCostCny());
        out.put("billedCny", ledger.getBilledCny());
        return out;
    }

    @Data
    public static class PromptUpsertReq {
        private String name;
        private String description;
        private String engineType;
        private Long llmModelId;
        private Long videoModelId;
        private String ttsVoiceCode;
        private String systemPrompt;
        private Object variablesSchema;
        private Object renderConfig;
        private BigDecimal estimatedCostCny;
        private String status;
    }
}
