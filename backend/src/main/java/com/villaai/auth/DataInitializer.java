package com.villaai.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.config.AppProperties;
import com.villaai.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 首次启动自动初始化超级管理员账号与默认演示代理账号（含初始算力余额）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {
    private final SysUserMapper userMapper;
    private final AuthService authService;
    private final WalletService walletService;
    private final AppProperties props;

    @Override
    public void run(ApplicationArguments args) {
        String adminUser = props.getInit().getAdminUsername();
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, adminUser)) == 0) {
            SysUser admin = authService.createUserWithRole(
                    adminUser, "超级管理员", "13900000000", "品牌总部",
                    9999, "ADMIN", props.getInit().getAdminPassword());
            walletService.recharge(admin.getId(), "GIFT", new BigDecimal("1000.00"), admin.getId(), "管理员初始化体验池");
            log.info("Initialized default ADMIN account: username={}", adminUser);
        }

        String demoPhone = props.getInit().getDemoUserPhone();
        if (demoPhone != null && !demoPhone.isBlank()
                && userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, demoPhone)) == 0) {
            SysUser demo = authService.createUserWithRole(
                    demoPhone, "湖南代理 · 张建国", demoPhone, "湖南长沙",
                    20, "USER", props.getInit().getDemoUserPassword());
            walletService.recharge(demo.getId(), "GIFT", new BigDecimal("100.00"), 0L, "演示代理账号初始算力额度");
            log.info("Initialized default demo USER account: phone={}", demoPhone);
        }
    }
}
