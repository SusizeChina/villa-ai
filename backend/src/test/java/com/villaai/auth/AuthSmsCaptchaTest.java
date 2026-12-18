package com.villaai.auth;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.auth.mapper.SysRoleMapper;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.auth.mapper.SysUserRoleMapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.sms.AliyunCaptchaService;
import com.villaai.sms.AliyunSmsService;
import com.villaai.sms.SysSmsLog;
import com.villaai.sms.SysSmsLogMapper;
import com.villaai.system.SystemSettingService;
import com.villaai.wallet.UserWallet;
import com.villaai.wallet.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthSmsCaptchaTest {

    @Mock private SysUserMapper userMapper;
    @Mock private SysRoleMapper roleMapper;
    @Mock private SysUserRoleMapper userRoleMapper;
    @Mock private RbacService rbacService;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> valueOps;
    @Mock private WalletService walletService;
    @Mock private SystemSettingService settingService;
    @Mock private SysSmsLogMapper smsLogMapper;

    private AppProperties props;
    private AesGcmCrypto crypto;
    private PasswordEncoder passwordEncoder;
    private JwtTokenService jwtTokenService;
    private AliyunCaptchaService captchaService;
    private AliyunSmsService smsService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        props = new AppProperties();
        props.getJwt().setSecret("TestJwtSecretKeyThatIsLongEnoughForHmacSha256Signature!");
        props.getCrypto().setMasterKey("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        props.getCaptcha().setProvider("mock");
        props.getSms().setProvider("mock");
        props.getSms().setDailyLimitPerPhone(10);
        props.getSms().setDailyLimitPerIp(30);

        crypto = new AesGcmCrypto(props);
        passwordEncoder = new BCryptPasswordEncoder();
        jwtTokenService = new JwtTokenService(props);
        captchaService = new AliyunCaptchaService(props, settingService, crypto, redis);
        smsService = new AliyunSmsService(props, settingService, crypto, redis, smsLogMapper, new ObjectMapper());
        authService = new AuthService(userMapper, roleMapper, userRoleMapper, rbacService,
                jwtTokenService, passwordEncoder, redis, walletService, smsService, settingService, props);
    }

    @Test
    void captchaVerify_rejectsBlankAndReplayedParams() {
        assertFalse(captchaService.verify(""));
        assertFalse(captchaService.verify(null));

        when(redis.opsForValue()).thenReturn(valueOps);
        when(settingService.get(eq("captcha_provider"), anyString())).thenReturn("mock");
        // 首次消费成功返回 true，第二次重放返回 false
        when(valueOps.setIfAbsent(startsWith("villa:captcha:used:"), eq("1"), any(Duration.class)))
                .thenReturn(true, false);

        assertTrue(captchaService.verify("VALID_CAPTCHA_PARAM_123"));
        assertFalse(captchaService.verify("VALID_CAPTCHA_PARAM_123"), "Replayed captcha param must be blocked");
    }

    @Test
    void captchaAdminConfig_savesAppIdAndEncryptsSecretAndExposesQuickApplyUrl() {
        captchaService.saveAdminConfig(Map.of(
                "provider", "aliyun",
                "appId", "app_villa_2026",
                "prefix", "px99a1",
                "sceneId", "scene_login_01",
                "accessKeySecret", "aliyun-sk-topsecret-9988"
        ), 10001L);

        verify(settingService).set(eq("aliyun_captcha_app_id"), eq("app_villa_2026"), anyString(), eq(10001L));
        verify(settingService).set(eq("aliyun_captcha_prefix"), eq("px99a1"), anyString(), eq(10001L));
        verify(settingService).set(eq("aliyun_captcha_scene_id"), eq("scene_login_01"), anyString(), eq(10001L));
        verify(settingService).set(eq("aliyun_captcha_access_key_secret_enc"),
                argThat(enc -> enc != null && !enc.contains("topsecret") && "aliyun-sk-topsecret-9988".equals(crypto.decrypt(enc))),
                anyString(), eq(10001L));

        when(settingService.get(eq("captcha_provider"), anyString())).thenReturn("aliyun");
        when(settingService.get(eq("aliyun_captcha_app_id"), anyString())).thenReturn("app_villa_2026");
        when(settingService.get(eq("aliyun_captcha_prefix"), anyString())).thenReturn("px99a1");
        when(settingService.get(eq("aliyun_captcha_scene_id"), anyString())).thenReturn("scene_login_01");
        when(settingService.get(eq("aliyun_captcha_endpoint"), anyString())).thenReturn("captcha.cn-shanghai.aliyuncs.com");
        when(settingService.get(eq("aliyun_captcha_access_key_id"), anyString())).thenReturn("LTAI5tTest");
        when(settingService.get(eq("aliyun_captcha_access_key_secret_enc"), anyString())).thenReturn(crypto.encrypt("aliyun-sk-topsecret-9988"));
        when(settingService.get(eq("aliyun_captcha_apply_url"), anyString())).thenReturn(AliyunCaptchaService.APPLY_CONSOLE_URL);

        Map<String, Object> adminView = captchaService.getAdminConfigView();
        assertEquals("app_villa_2026", adminView.get("appId"));
        assertTrue(String.valueOf(adminView.get("applyConsoleUrl")).contains("captcha2"));
        assertFalse(String.valueOf(adminView.get("accessKeySecretMasked")).contains("topsecret"));
    }

    @Test
    void smsSend_enforcesCooldownAndDailyPhoneAndIpLimits() {
        // 1. 60秒冷却期命中
        when(redis.hasKey("villa:sms:cooldown:13800136210")).thenReturn(true);
        BusinessException ex1 = assertThrows(BusinessException.class,
                () -> smsService.sendLoginCode("13800136210", "1.2.3.4"));
        assertEquals(42900, ex1.getCode());

        // 2. 单手机号超过每日 10 条上限
        when(redis.hasKey("villa:sms:cooldown:13800136210")).thenReturn(false);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(startsWith("villa:sms:limit:phone:"))).thenReturn(11L);
        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> smsService.sendLoginCode("13800136210", "1.2.3.4"));
        assertEquals(42900, ex2.getCode());

        // 3. 单 IP 超过每日 30 条上限
        when(valueOps.increment(startsWith("villa:sms:limit:phone:"))).thenReturn(1L);
        when(valueOps.increment(startsWith("villa:sms:limit:ip:"))).thenReturn(31L);
        BusinessException ex3 = assertThrows(BusinessException.class,
                () -> smsService.sendLoginCode("13800136210", "1.2.3.4"));
        assertEquals(42900, ex3.getCode());

        // 4. 正常发送（mock模式）记录 sys_sms_log 并返回 6 位调试码
        when(valueOps.increment(startsWith("villa:sms:limit:ip:"))).thenReturn(1L);
        when(settingService.get(eq("sms_provider"), anyString())).thenReturn("mock");
        when(settingService.get(eq("aliyun_sms_tpl_login"), anyString())).thenReturn("SMS_001");
        when(settingService.get(eq("aliyun_sms_sign_name"), anyString())).thenReturn("乡墅智影");

        AliyunSmsService.SmsSendResult res = smsService.sendLoginCode("13800136210", "1.2.3.4");
        assertTrue(res.success());
        assertNotNull(res.debugCode());
        assertEquals(6, res.debugCode().length());
        verify(smsLogMapper, times(1)).insert(any(SysSmsLog.class));
    }

    @Test
    void smsVerifyCode_invalidatesAfter5WrongAttempts() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("villa:sms:code:login:13800136210")).thenReturn("654321:4");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> smsService.verifyLoginCode("13800136210", "000000"));
        assertTrue(ex.getMessage().contains("已作废"));
        verify(redis, times(1)).delete("villa:sms:code:login:13800136210");
    }

    @Test
    void loginByPassword_blocksNonAdminFromAdminTabAndBlocksDisabledUsers() {
        SysUser normalUser = new SysUser();
        normalUser.setId(2001L);
        normalUser.setUsername("13800136210");
        normalUser.setDisplayName("湖南代理");
        normalUser.setStatus(1);
        normalUser.setPasswordHash(passwordEncoder.encode("User@123456"));

        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(normalUser);
        when(rbacService.loadUserAuthz(2001L)).thenReturn(new RbacService.UserAuthz(List.of("USER"), List.of("studio:use")));

        // AC-01: 普通用户尝试走 ADMIN 入口被 403 拦截
        BusinessException ex = assertThrows(BusinessException.class,
                () -> authService.loginByPassword("13800136210", "User@123456", "ADMIN", true, "127.0.0.1"));
        assertEquals(40300, ex.getCode());

        // 被禁用用户被 403 拦截
        normalUser.setStatus(0);
        BusinessException exDisabled = assertThrows(BusinessException.class,
                () -> authService.loginByPassword("13800136210", "User@123456", "USER", true, "127.0.0.1"));
        assertEquals(40300, exDisabled.getCode());
    }

    @Test
    void loginBySms_blocksUnregisteredPhoneWhenAutoRegisterDisabled() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("villa:sms:code:login:13999999999")).thenReturn("123456:0");
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(settingService.getBoolean("allow_sms_auto_register", false)).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authService.loginBySms("13999999999", "123456", "USER", true, "127.0.0.1"));
        assertEquals(40300, ex.getCode());
        assertTrue(ex.getMessage().contains("尚未建档"));
    }

    @Test
    void logout_writesAccessJtiToRedisBlacklistAndQuotaRollbacksOnOverflow() {
        when(redis.opsForValue()).thenReturn(valueOps);
        AuthPrincipal principal = AuthPrincipal.builder()
                .userId(1001L).jti("jti-abc-123")
                .tokenExpEpochSec(Instant.now().getEpochSecond() + 3600).build();
        authService.logout(principal);
        verify(valueOps).set(eq("villa:auth:blacklist:jti-abc-123"), eq("1"), any(Duration.class));

        SysUser u = new SysUser();
        u.setId(1001L);
        u.setDailyQuota(20);
        when(userMapper.selectById(1001L)).thenReturn(u);
        when(valueOps.increment(startsWith("villa:quota:daily:1001:"), eq(3L))).thenReturn(22L);

        BusinessException qEx = assertThrows(BusinessException.class,
                () -> authService.consumeDailyQuota(1001L, 3));
        assertEquals(42900, qEx.getCode());
        verify(valueOps).decrement(startsWith("villa:quota:daily:1001:"), eq(3L));
    }

    @Test
    void loginSuccess_issuesValidJwtWithSnowflakeSubjectAndUserView() {
        SysUser user = new SysUser();
        user.setId(1912345678901234567L);
        user.setUsername("admin");
        user.setDisplayName("超级管理员");
        user.setStatus(1);
        user.setDailyQuota(9999);
        user.setPasswordHash(passwordEncoder.encode("Admin@123456"));

        UserWallet w = new UserWallet();
        w.setBalanceCny(new BigDecimal("1000.000000"));
        w.setFrozenCny(BigDecimal.ZERO);
        w.setTotalRechargedCny(new BigDecimal("1000.000000"));
        w.setTotalConsumedCny(BigDecimal.ZERO);
        w.setAllowOverdraft(0);

        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(user);
        when(rbacService.loadUserAuthz(user.getId())).thenReturn(new RbacService.UserAuthz(List.of("ADMIN"), List.of("provider:write")));
        when(redis.opsForValue()).thenReturn(valueOps);
        when(walletService.getOrCreateWallet(user.getId())).thenReturn(w);

        Map<String, Object> result = authService.loginByPassword("admin", "Admin@123456", "ADMIN", true, "127.0.0.1");
        String accessToken = (String) result.get("accessToken");
        assertNotNull(accessToken);
        assertEquals(String.valueOf(user.getId()), jwtTokenService.parseClaims(accessToken).getSubject());
    }
}
