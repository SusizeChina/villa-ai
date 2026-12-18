package com.villaai.billing;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.auth.SysUser;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.billing.mapper.UsageLedgerMapper;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.mapper.PromptTemplateMapper;
import com.villaai.provider.AiModel;
import com.villaai.provider.AiProvider;
import com.villaai.provider.LlmResponse;
import com.villaai.video.VideoTask;
import com.villaai.video.mapper.VideoTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BillingService {
    private final UsageLedgerMapper ledgerMapper;
    private final VideoTaskMapper taskMapper;
    private final SysUserMapper userMapper;
    private final PromptTemplateMapper templateMapper;

    public UsageLedger recordLlmUsage(Long taskId, Long userId, AiProvider provider, AiModel model,
                                      String callStage, LlmResponse llm) {
        CostCalculator.CostPair pair = CostCalculator.calculateTokenCost(model, llm.promptTokens(), llm.completionTokens());
        UsageLedger row = new UsageLedger();
        row.setTaskId(taskId != null ? taskId : 0L);
        row.setUserId(userId);
        row.setProviderId(provider.getId());
        row.setModelId(model.getId());
        row.setProviderCodeSnapshot(provider.getProviderCode());
        row.setModelCodeSnapshot(model.getModelCode());
        row.setCallStage(callStage);
        row.setPromptTokens(llm.promptTokens());
        row.setCompletionTokens(llm.completionTokens());
        row.setTotalTokens(llm.totalTokens());
        row.setVideoSeconds(BigDecimal.ZERO);
        row.setTtsChars(0);
        row.setInputPriceSnapshot(model.getInputPriceCny());
        row.setOutputPriceSnapshot(model.getOutputPriceCny());
        row.setUnitPriceSnapshot(BigDecimal.ZERO);
        row.setMultiplierSnapshot(model.getDisplayMultiplier());
        row.setCostCny(pair.costCny());
        row.setBilledCny(pair.billedCny());
        row.setLatencyMs(llm.latencyMs());
        row.setSuccess(1);
        row.setCreatedAt(LocalDateTime.now());
        ledgerMapper.insert(row);
        return row;
    }

    public UsageLedger recordVideoApiUsage(Long taskId, Long userId, AiProvider provider, AiModel model,
                                           BigDecimal seconds, int latencyMs) {
        CostCalculator.CostPair pair = CostCalculator.calculateVideoApiCost(model, seconds);
        UsageLedger row = new UsageLedger();
        row.setTaskId(taskId != null ? taskId : 0L);
        row.setUserId(userId);
        row.setProviderId(provider.getId());
        row.setModelId(model.getId());
        row.setProviderCodeSnapshot(provider.getProviderCode());
        row.setModelCodeSnapshot(model.getModelCode());
        row.setCallStage("VIDEO_API");
        row.setPromptTokens(0);
        row.setCompletionTokens(0);
        row.setTotalTokens(0);
        row.setVideoSeconds(seconds != null ? seconds : new BigDecimal("5.00"));
        row.setTtsChars(0);
        row.setInputPriceSnapshot(BigDecimal.ZERO);
        row.setOutputPriceSnapshot(BigDecimal.ZERO);
        row.setUnitPriceSnapshot(model.getUnitPriceCny());
        row.setMultiplierSnapshot(model.getDisplayMultiplier());
        row.setCostCny(pair.costCny());
        row.setBilledCny(pair.billedCny());
        row.setLatencyMs(latencyMs);
        row.setSuccess(1);
        row.setCreatedAt(LocalDateTime.now());
        ledgerMapper.insert(row);
        return row;
    }

    public Map<String, Object> getAdminOverview(int days, Long providerId, Long userId) {
        LocalDateTime since = LocalDate.now().minusDays(days - 1L).atStartOfDay();
        List<UsageLedger> ledgers = ledgerMapper.selectList(new LambdaQueryWrapper<UsageLedger>()
                .ge(UsageLedger::getCreatedAt, since)
                .eq(providerId != null, UsageLedger::getProviderId, providerId)
                .eq(userId != null, UsageLedger::getUserId, userId));

        List<VideoTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<VideoTask>()
                .ge(VideoTask::getCreatedAt, since)
                .eq(userId != null, VideoTask::getUserId, userId)
                .eq(VideoTask::getStatus, "COMPLETED"));

        long totalVideos = tasks.size();
        long totalPromptTokens = ledgers.stream().mapToLong(l -> l.getPromptTokens() != null ? l.getPromptTokens() : 0).sum();
        long totalCompTokens = ledgers.stream().mapToLong(l -> l.getCompletionTokens() != null ? l.getCompletionTokens() : 0).sum();
        long totalTokens = totalPromptTokens + totalCompTokens;
        BigDecimal totalCost = ledgers.stream()
                .map(l -> l.getCostCny() != null ? l.getCostCny() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(6, RoundingMode.HALF_UP);
        BigDecimal totalBilled = ledgers.stream()
                .map(l -> l.getBilledCny() != null ? l.getBilledCny() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(6, RoundingMode.HALF_UP);
        BigDecimal avgCost = totalVideos > 0
                ? totalCost.divide(BigDecimal.valueOf(totalVideos), 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        // 每日趋势
        Map<LocalDate, Long> videoByDay = tasks.stream().collect(
                Collectors.groupingBy(t -> t.getCreatedAt().toLocalDate(), Collectors.counting()));
        Map<LocalDate, BigDecimal> costByDay = ledgers.stream().collect(
                Collectors.groupingBy(l -> l.getCreatedAt().toLocalDate(),
                        Collectors.reducing(BigDecimal.ZERO, l -> l.getCostCny() == null ? BigDecimal.ZERO : l.getCostCny(), BigDecimal::add)));

        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        DateTimeFormatter mdFmt = DateTimeFormatter.ofPattern("MM-dd");
        for (int i = days - 1; i >= 0; i--) {
            LocalDate d = LocalDate.now().minusDays(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("label", i == 0 ? "今天" : d.format(mdFmt));
            item.put("videoCount", videoByDay.getOrDefault(d, 0L));
            item.put("costCny", costByDay.getOrDefault(d, BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP));
            dailyTrend.add(item);
        }

        // 各厂商占比
        Map<String, BigDecimal> byProvider = ledgers.stream().collect(
                Collectors.groupingBy(UsageLedger::getProviderCodeSnapshot,
                        Collectors.reducing(BigDecimal.ZERO, l -> l.getCostCny() == null ? BigDecimal.ZERO : l.getCostCny(), BigDecimal::add)));
        List<Map<String, Object>> providerShare = byProvider.entrySet().stream()
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .map(e -> {
                    BigDecimal pct = totalCost.compareTo(BigDecimal.ZERO) > 0
                            ? e.getValue().multiply(BigDecimal.valueOf(100)).divide(totalCost, 1, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("providerCode", e.getKey());
                    p.put("costCny", e.getValue().setScale(4, RoundingMode.HALF_UP));
                    p.put("percent", pct);
                    return p;
                }).toList();

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("totalVideos", totalVideos);
        kpi.put("totalPromptTokens", totalPromptTokens);
        kpi.put("totalCompletionTokens", totalCompTokens);
        kpi.put("totalTokens", totalTokens);
        kpi.put("totalCostCny", totalCost);
        kpi.put("totalBilledCny", totalBilled);
        kpi.put("avgCostPerVideoCny", avgCost);

        return Map.of(
                "kpi", kpi,
                "dailyTrend", dailyTrend,
                "providerShare", providerShare
        );
    }

    public Map<String, Object> getAdminTaskAuditTable(int page, int size, int days) {
        LocalDateTime since = LocalDate.now().minusDays(days - 1L).atStartOfDay();
        Page<VideoTask> taskPage = taskMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<VideoTask>()
                        .ge(VideoTask::getCreatedAt, since)
                        .orderByDesc(VideoTask::getCreatedAt));

        Map<Long, String> userNames = userMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysUser::getId, SysUser::getDisplayName, (a, b) -> a));
        Map<Long, String> tplNames = templateMapper.selectList(null).stream()
                .collect(Collectors.toMap(PromptTemplate::getId, PromptTemplate::getName, (a, b) -> a));

        List<Map<String, Object>> records = taskPage.getRecords().stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("taskNo", t.getTaskNo());
            row.put("userName", userNames.getOrDefault(t.getUserId(), String.valueOf(t.getUserId())));
            row.put("templateName", tplNames.getOrDefault(t.getTemplateId(), "-"));
            row.put("engineType", t.getEngineType());
            row.put("status", t.getStatus());
            row.put("promptTokens", t.getTotalPromptTokens());
            row.put("completionTokens", t.getTotalCompTokens());
            row.put("totalTokens", (t.getTotalPromptTokens() != null ? t.getTotalPromptTokens() : 0)
                    + (t.getTotalCompTokens() != null ? t.getTotalCompTokens() : 0));
            row.put("costCny", t.getTotalCostCny());
            row.put("billedCny", t.getTotalBilledCny());
            row.put("fileStatus", t.getFileStatus());
            row.put("expiresAt", t.getExpiresAt());
            row.put("createdAt", t.getCreatedAt());
            return row;
        }).toList();

        return Map.of(
                "total", taskPage.getTotal(),
                "page", page,
                "size", size,
                "records", records
        );
    }

    public String exportCsvWithBom(int days) {
        LocalDateTime since = LocalDate.now().minusDays(days - 1L).atStartOfDay();
        List<UsageLedger> list = ledgerMapper.selectList(new LambdaQueryWrapper<UsageLedger>()
                .ge(UsageLedger::getCreatedAt, since)
                .orderByDesc(UsageLedger::getCreatedAt));
        Map<Long, String> userNames = userMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysUser::getId, SysUser::getDisplayName, (a, b) -> a));

        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("流水ID,任务ID,用户,厂商,模型,调用阶段,输入Tokens,输出Tokens,总Tokens,视频时长(s),真实成本(元),折算费用(元),耗时(ms),时间\n");
        for (UsageLedger l : list) {
            sb.append(l.getId()).append(',')
                    .append(l.getTaskId()).append(',')
                    .append(escapeCsv(userNames.getOrDefault(l.getUserId(), String.valueOf(l.getUserId())))).append(',')
                    .append(escapeCsv(l.getProviderCodeSnapshot())).append(',')
                    .append(escapeCsv(l.getModelCodeSnapshot())).append(',')
                    .append(l.getCallStage()).append(',')
                    .append(l.getPromptTokens()).append(',')
                    .append(l.getCompletionTokens()).append(',')
                    .append(l.getTotalTokens()).append(',')
                    .append(l.getVideoSeconds()).append(',')
                    .append(l.getCostCny()).append(',')
                    .append(l.getBilledCny()).append(',')
                    .append(l.getLatencyMs()).append(',')
                    .append(l.getCreatedAt()).append('\n');
        }
        return sb.toString();
    }

    private String escapeCsv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
