package com.villaai.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.auth.mapper.SysPermissionMapper;
import com.villaai.auth.mapper.SysRoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RbacService {
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permMapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public record UserAuthz(List<String> roles, List<String> permissions) {}

    public UserAuthz loadUserAuthz(Long userId) {
        String key = "villa:auth:perms:" + userId;
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null && !cached.isBlank()) {
                return objectMapper.readValue(cached, new TypeReference<>() {});
            }
        } catch (Exception ignored) {}

        List<String> roles = roleMapper.findRolesByUserId(userId).stream()
                .map(SysRole::getRoleCode).toList();
        List<String> perms = permMapper.findPermCodesByUserId(userId);
        UserAuthz authz = new UserAuthz(roles, perms);
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(authz), Duration.ofMinutes(15));
        } catch (Exception ignored) {}
        return authz;
    }

    public void evictUserAuthz(Long userId) {
        redis.delete("villa:auth:perms:" + userId);
    }
}
