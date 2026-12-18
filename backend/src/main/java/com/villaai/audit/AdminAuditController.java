package com.villaai.audit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@RequiredArgsConstructor
public class AdminAuditController {
    private final SysAuditLogMapper mapper;

    @GetMapping
    @PreAuthorize("hasAuthority('audit:read')")
    public ApiResponse<Page<SysAuditLog>> list(
            @RequestParam(required = false) String module,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        LambdaQueryWrapper<SysAuditLog> qw = new LambdaQueryWrapper<SysAuditLog>()
                .eq(module != null && !module.isBlank(), SysAuditLog::getModule, module)
                .orderByDesc(SysAuditLog::getCreatedAt);
        return ApiResponse.ok(mapper.selectPage(new Page<>(page, size), qw));
    }
}
