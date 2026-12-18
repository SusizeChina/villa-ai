package com.villaai.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.auth.mapper.SysRoleMapper;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.auth.mapper.SysUserRoleMapper;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.sms.AliyunSmsService;
import com.villaai.system.SystemSettingService;
import com.villaai.wallet.UserWallet;
import com.villaai.wallet.WalletService;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final RbacService rbacService;
    private final JwtTokenService jwtTokenService;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redis;
    private final WalletService walletService;
    private final AliyunSmsService smsService;
    private final SystemSettingService settingService;
    private final AppProperties props;

    public Map<String, Object> loginByPassword(String username, String password, String expectedRole, boolean rememberMe, String clientIp) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username)
                .or().eq(SysUser::getPhone, username));
        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw BusinessException.unauthorized("账号或密码错误");
        }
        return completeLogin(user, expectedRole, rememberMe, clientIp);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> loginBySms(String phone, String code, String expectedRole, boolean rememberMe, String clientIp) {
        smsService.verifyLoginCode(phone, code);
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getPhone, phone)
                .or().eq(SysUser::getUsername, phone));

        if (user == null) {
            boolean allowAutoReg = settingService.getBoolean("allow_sms_auto_register", props.getSms().isAllowAutoRegister());
            if (!allowAutoReg || "ADMIN".equalsIgnoreCase(expectedRole)) {
                throw BusinessException.forbidden("该手机号尚未建档开通，请联系总部管理员开通代理账号");
            }
            user = createUserWithRole(phone, "代理-" + phone.substring(Math.max(0, phone.length() - 4)),
                    phone, null, settingService.getInt("default_user_daily_quota", 20), "USER", "SmsAuto@" + phone);
            walletService.recharge(user.getId(), "GIFT", new BigDecimal("5.00"), 0L, "短信注册赠送体验额度");
        }
        return completeLogin(user, expectedRole, rememberMe, clientIp);
    }

    private Map<String, Object> completeLogin(SysUser user, String expectedRole, boolean rememberMe, String clientIp) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw BusinessException.forbidden("该账号已被禁用，请联系管理员");
        }
        RbacService.UserAuthz authz = rbacService.loadUserAuthz(user.getId());
        if (expectedRole != null && !expectedRole.isBlank()) {
            if ("ADMIN".equalsIgnoreCase(expectedRole) && !authz.roles().contains("ADMIN")) {
                throw BusinessException.forbidden("当前账号不是管理员，请切换至「普通用户 / 代理登录」");
            }
        }
        user.setLastLoginAt(LocalDateTime.now());
        user.setLastLoginIp(clientIp);
        userMapper.updateById(user);

        JwtTokenService.IssuedTokens tokens = jwtTokenService.issue(user, authz.roles(), rememberMe);
        long refreshDays = rememberMe ? props.getJwt().getRefreshTtlSeconds() : props.getJwt().getAccessTtlSeconds() * 2;
        redis.opsForValue().set("villa:auth:refresh:" + user.getId() + ":" + tokens.refreshJti(),
                "1", Duration.ofSeconds(refreshDays));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("accessToken", tokens.accessToken());
        res.put("refreshToken", tokens.refreshToken());
        res.put("expiresInSec", tokens.expiresInSec());
        res.put("user", buildUserView(user, authz));
        return res;
    }

    public Map<String, Object> refresh(String refreshToken) {
        Claims claims;
        try {
            claims = jwtTokenService.parseClaims(refreshToken);
        } catch (Exception e) {
            throw BusinessException.unauthorized("登录凭证已失效，请重新登录");
        }
        if (!"refresh".equals(claims.get("typ", String.class))) {
            throw BusinessException.unauthorized("无效的刷新令牌");
        }
        Long userId = Long.parseLong(claims.getSubject());
        String oldJti = claims.getId();
        String refreshKey = "villa:auth:refresh:" + userId + ":" + oldJti;
        if (!Boolean.TRUE.equals(redis.hasKey(refreshKey))) {
            throw BusinessException.unauthorized("登录会话已过期或已被注销");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getStatus() != 1) {
            throw BusinessException.forbidden("账号已被禁用");
        }
        redis.delete(refreshKey);

        RbacService.UserAuthz authz = rbacService.loadUserAuthz(userId);
        JwtTokenService.IssuedTokens tokens = jwtTokenService.issue(user, authz.roles(), true);
        redis.opsForValue().set("villa:auth:refresh:" + userId + ":" + tokens.refreshJti(),
                "1", Duration.ofSeconds(props.getJwt().getRefreshTtlSeconds()));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("accessToken", tokens.accessToken());
        res.put("refreshToken", tokens.refreshToken());
        res.put("expiresInSec", tokens.expiresInSec());
        res.put("user", buildUserView(user, authz));
        return res;
    }

    public void logout(AuthPrincipal principal) {
        long remain = principal.getTokenExpEpochSec() - Instant.now().getEpochSecond();
        if (remain > 0) {
            redis.opsForValue().set("villa:auth:blacklist:" + principal.getJti(), "1", Duration.ofSeconds(remain));
        }
    }

    public Map<String, Object> getCurrentUserProfile(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw BusinessException.unauthorized("用户不存在");
        }
        return buildUserView(user, rbacService.loadUserAuthz(userId));
    }

    public Map<String, Object> buildUserView(SysUser user, RbacService.UserAuthz authz) {
        UserWallet wallet = walletService.getOrCreateWallet(user.getId());
        int todayUsed = getTodayUsedQuota(user.getId());
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("id", user.getId());
        u.put("username", user.getUsername());
        u.put("displayName", user.getDisplayName());
        u.put("phone", user.getPhone());
        u.put("regionTag", user.getRegionTag());
        u.put("status", user.getStatus());
        u.put("roles", authz.roles());
        u.put("permissions", authz.permissions());
        u.put("dailyQuota", user.getDailyQuota());
        u.put("todayUsed", todayUsed);
        u.put("balanceCny", wallet.getBalanceCny());
        u.put("frozenCny", wallet.getFrozenCny());
        u.put("totalRechargedCny", wallet.getTotalRechargedCny());
        u.put("totalConsumedCny", wallet.getTotalConsumedCny());
        u.put("allowOverdraft", wallet.getAllowOverdraft() != null && wallet.getAllowOverdraft() == 1);
        return u;
    }

    public int getTodayUsedQuota(Long userId) {
        String key = quotaKey(userId);
        String val = redis.opsForValue().get(key);
        return val == null ? 0 : Integer.parseInt(val);
    }

    public void consumeDailyQuota(Long userId, int count) {
        SysUser user = userMapper.selectById(userId);
        int limit = user != null && user.getDailyQuota() != null ? user.getDailyQuota() : 20;
        String key = quotaKey(userId);
        Long after = redis.opsForValue().increment(key, count);
        if (after != null && after == count) {
            redis.expire(key, Duration.ofHours(48));
        }
        if (after != null && after > limit) {
            redis.opsForValue().decrement(key, count);
            throw BusinessException.tooManyRequests("已超过今日视频生成上限（" + limit + " 条/天），请联系管理员调高额度");
        }
    }

    public void releaseDailyQuota(Long userId, int count) {
        String key = quotaKey(userId);
        Long val = redis.opsForValue().decrement(key, count);
        if (val != null && val < 0) {
            redis.opsForValue().set(key, "0", Duration.ofHours(48));
        }
    }

    private String quotaKey(Long userId) {
        return "villa:quota:daily:" + userId + ":" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser createUserWithRole(String username, String displayName, String phone, String regionTag,
                                      int dailyQuota, String roleCode, String rawPassword) {
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setDisplayName(displayName);
        u.setPhone(phone);
        u.setRegionTag(regionTag);
        u.setDailyQuota(dailyQuota);
        u.setStatus(1);
        u.setPasswordHash(passwordEncoder.encode(rawPassword));
        userMapper.insert(u);

        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, roleCode));
        if (role != null) {
            SysUserRole ur = new SysUserRole();
            ur.setUserId(u.getId());
            ur.setRoleId(role.getId());
            ur.setCreatedAt(LocalDateTime.now());
            userRoleMapper.insert(ur);
        }
        walletService.getOrCreateWallet(u.getId());
        return u;
    }
}
