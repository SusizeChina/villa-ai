package com.villaai.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.audit.AuditLog;
import com.villaai.auth.mapper.*;
import com.villaai.common.ApiResponse;
import com.villaai.common.BusinessException;
import com.villaai.sms.AliyunSmsService;
import com.villaai.wallet.UserWallet;
import com.villaai.wallet.WalletService;
import com.villaai.wallet.WalletTx;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminUserRbacController {
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRolePermissionMapper rolePermMapper;
    private final RbacService rbacService;
    private final AuthService authService;
    private final WalletService walletService;
    private final AliyunSmsService smsService;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redis;

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('user:read')")
    public ApiResponse<List<Map<String, Object>>> listUsers() {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>().orderByDesc(SysUser::getCreatedAt));
        List<Map<String, Object>> list = users.stream().map(u -> {
            RbacService.UserAuthz authz = rbacService.loadUserAuthz(u.getId());
            Map<String, Object> item = authService.buildUserView(u, authz);
            item.put("lastLoginAt", u.getLastLoginAt());
            item.put("createdAt", u.getCreatedAt());
            return item;
        }).toList();
        return ApiResponse.ok(list);
    }

    @PostMapping("/users")
    @PreAuthorize("hasAuthority('user:write')")
    @AuditLog(module = "USER", action = "CREATE_USER", targetType = "SYS_USER")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Map<String, Object>> createUser(@Valid @RequestBody CreateUserReq req) {
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.getUsername()));
        if (exists != null && exists > 0) {
            throw new BusinessException("该登录账号已存在");
        }
        SysUser user = authService.createUserWithRole(
                req.getUsername().trim(),
                req.getDisplayName().trim(),
                req.getPhone(),
                req.getRegionTag(),
                req.getDailyQuota() != null ? req.getDailyQuota() : 20,
                req.getRoleCode() != null ? req.getRoleCode() : "USER",
                req.getPassword());
        if (req.getInitialBalanceCny() != null && req.getInitialBalanceCny().compareTo(BigDecimal.ZERO) > 0) {
            walletService.recharge(user.getId(), "GIFT", req.getInitialBalanceCny(),
                    AuthContext.current().getUserId(), "开户初始赠送算力额度");
        }
        return ApiResponse.ok(authService.buildUserView(user, rbacService.loadUserAuthz(user.getId())));
    }

    @PutMapping("/users/{userId}")
    @PreAuthorize("hasAuthority('user:write')")
    @AuditLog(module = "USER", action = "UPDATE_USER", targetType = "SYS_USER")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Void> updateUser(@PathVariable Long userId, @RequestBody UpdateUserReq req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw BusinessException.notFound("用户不存在");

        if (req.getDisplayName() != null) user.setDisplayName(req.getDisplayName());
        if (req.getPhone() != null) user.setPhone(req.getPhone());
        if (req.getRegionTag() != null) user.setRegionTag(req.getRegionTag());
        if (req.getDailyQuota() != null) user.setDailyQuota(req.getDailyQuota());
        if (req.getPassword() != null && !req.getPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        }
        if (req.getStatus() != null) {
            user.setStatus(req.getStatus());
            if (req.getStatus() == 0) {
                // 秒级踢人下线
                redis.opsForValue().set("villa:auth:disabled:" + userId, "1", Duration.ofDays(8));
            } else {
                redis.delete("villa:auth:disabled:" + userId);
            }
        }
        userMapper.updateById(user);

        if (req.getAllowOverdraft() != null) {
            walletService.setAllowOverdraft(userId, Boolean.TRUE.equals(req.getAllowOverdraft()));
        }

        if (req.getRoleIds() != null && !req.getRoleIds().isEmpty()) {
            userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
            for (Long roleId : req.getRoleIds()) {
                SysUserRole ur = new SysUserRole();
                ur.setUserId(userId);
                ur.setRoleId(roleId);
                ur.setCreatedAt(LocalDateTime.now());
                userRoleMapper.insert(ur);
            }
            rbacService.evictUserAuthz(userId);
        }
        return ApiResponse.ok();
    }

    @PostMapping("/users/{userId}/wallet/recharge")
    @PreAuthorize("hasAuthority('user:write')")
    @AuditLog(module = "WALLET", action = "RECHARGE_WALLET", targetType = "USER_WALLET")
    public ApiResponse<WalletTx> rechargeWallet(@PathVariable Long userId, @Valid @RequestBody RechargeReq req) {
        SysUser target = userMapper.selectById(userId);
        if (target == null) throw BusinessException.notFound("用户不存在");
        WalletTx tx = walletService.recharge(
                userId,
                req.getTxType(),
                req.getAmountCny(),
                AuthContext.current().getUserId(),
                req.getRemark() != null ? req.getRemark() : "管理员手动充值");
        if (req.getAmountCny().compareTo(BigDecimal.ZERO) > 0) {
            smsService.notifyRechargeSuccess(userId, target.getPhone(), req.getAmountCny(), tx.getBalanceAfter());
        }
        return ApiResponse.ok(tx);
    }

    @GetMapping("/wallet/transactions")
    @PreAuthorize("hasAuthority('user:read')")
    public ApiResponse<Page<WalletTx>> listWalletTx(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String txType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(walletService.listTransactions(userId, txType, page, size));
    }

    @GetMapping("/rbac/roles")
    @PreAuthorize("hasAuthority('rbac:manage')")
    public ApiResponse<List<Map<String, Object>>> listRoles() {
        List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<SysRole>().orderByAsc(SysRole::getId));
        return ApiResponse.ok(roles.stream().map(r -> {
            List<Long> permIds = rolePermMapper.selectList(
                    new LambdaQueryWrapper<SysRolePermission>().eq(SysRolePermission::getRoleId, r.getId()))
                    .stream().map(SysRolePermission::getPermissionId).toList();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("roleCode", r.getRoleCode());
            m.put("roleName", r.getRoleName());
            m.put("description", r.getDescription());
            m.put("isSystem", r.getIsSystem() == 1);
            m.put("permissionIds", permIds);
            return m;
        }).toList());
    }

    @PostMapping("/rbac/roles")
    @PreAuthorize("hasAuthority('rbac:manage')")
    @AuditLog(module = "RBAC", action = "CREATE_ROLE", targetType = "SYS_ROLE")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<SysRole> createRole(@Valid @RequestBody CreateRoleReq req) {
        SysRole role = new SysRole();
        role.setRoleCode(req.getRoleCode().toUpperCase().trim());
        role.setRoleName(req.getRoleName().trim());
        role.setDescription(req.getDescription());
        role.setIsSystem(0);
        role.setStatus(1);
        roleMapper.insert(role);
        if (req.getPermissionIds() != null) {
            for (Long pid : req.getPermissionIds()) {
                SysRolePermission rp = new SysRolePermission();
                rp.setRoleId(role.getId());
                rp.setPermissionId(pid);
                rp.setCreatedAt(LocalDateTime.now());
                rolePermMapper.insert(rp);
            }
        }
        return ApiResponse.ok(role);
    }

    @GetMapping("/rbac/permissions")
    @PreAuthorize("hasAuthority('rbac:manage')")
    public ApiResponse<List<SysPermission>> listPermissions() {
        return ApiResponse.ok(permMapper.selectList(new LambdaQueryWrapper<SysPermission>().orderByAsc(SysPermission::getSortOrder)));
    }

    @Data
    public static class CreateUserReq {
        @NotBlank(message = "登录账号不能为空")
        private String username;
        @NotBlank(message = "显示名称不能为空")
        private String displayName;
        @NotBlank(message = "初始密码不能为空")
        private String password;
        private String phone;
        private String regionTag;
        private Integer dailyQuota = 20;
        private String roleCode = "USER";
        private BigDecimal initialBalanceCny = new BigDecimal("50.00");
    }

    @Data
    public static class UpdateUserReq {
        private String displayName;
        private String phone;
        private String regionTag;
        private Integer status;
        private Integer dailyQuota;
        private String password;
        private Boolean allowOverdraft;
        private List<Long> roleIds;
    }

    @Data
    public static class RechargeReq {
        @NotBlank
        private String txType = "RECHARGE";
        @NotNull
        private BigDecimal amountCny;
        private String remark;
    }

    @Data
    public static class CreateRoleReq {
        @NotBlank
        private String roleCode;
        @NotBlank
        private String roleName;
        private String description;
        private List<Long> permissionIds;
    }
}
