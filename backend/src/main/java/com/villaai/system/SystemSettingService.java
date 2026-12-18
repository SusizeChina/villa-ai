package com.villaai.system;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SystemSettingService {
    private final SystemSettingMapper mapper;

    public String get(String key, String defaultVal) {
        SystemSetting row = mapper.selectOne(new LambdaQueryWrapper<SystemSetting>()
                .eq(SystemSetting::getSettingKey, key));
        return row != null && row.getSettingValue() != null ? row.getSettingValue() : defaultVal;
    }

    public int getInt(String key, int defaultVal) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultVal)));
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }

    public boolean getBoolean(String key, boolean defaultVal) {
        return Boolean.parseBoolean(get(key, String.valueOf(defaultVal)));
    }

    public BigDecimal getDecimal(String key, BigDecimal defaultVal) {
        try {
            return new BigDecimal(get(key, defaultVal.toPlainString()));
        } catch (Exception e) {
            return defaultVal;
        }
    }

    public void set(String key, String value, String description, Long operatorId) {
        SystemSetting existing = mapper.selectOne(new LambdaQueryWrapper<SystemSetting>()
                .eq(SystemSetting::getSettingKey, key));
        if (existing == null) {
            SystemSetting s = new SystemSetting();
            s.setSettingKey(key);
            s.setSettingValue(value);
            s.setDescription(description);
            s.setUpdatedBy(operatorId);
            s.setUpdatedAt(LocalDateTime.now());
            mapper.insert(s);
        } else {
            existing.setSettingValue(value);
            if (description != null) existing.setDescription(description);
            existing.setUpdatedBy(operatorId);
            existing.setUpdatedAt(LocalDateTime.now());
            mapper.updateById(existing);
        }
    }

    public Map<String, String> getAllMap() {
        List<SystemSetting> list = mapper.selectList(null);
        return list.stream().collect(Collectors.toMap(
                SystemSetting::getSettingKey,
                s -> s.getSettingValue() == null ? "" : s.getSettingValue(),
                (a, b) -> b));
    }
}
