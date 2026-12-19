package com.villaai.prompt;

import com.villaai.audit.AuditLog;
import com.villaai.auth.AuthContext;
import com.villaai.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/prompts")
@RequiredArgsConstructor
public class AdminPromptController {
    private final PromptTemplateService promptService;

    @GetMapping
    @PreAuthorize("hasAuthority('prompt:read')")
    public ApiResponse<List<PromptTemplate>> list() {
        return ApiResponse.ok(promptService.listAllForAdmin());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('prompt:write')")
    @AuditLog(module = "PROMPT", action = "CREATE_PROMPT", targetType = "PROMPT_TEMPLATE")
    public ApiResponse<PromptTemplate> create(@RequestBody PromptTemplateService.PromptUpsertReq req) {
        return ApiResponse.ok(promptService.create(req, AuthContext.current().getUserId()));
    }

    @PutMapping("/{templateId}")
    @PreAuthorize("hasAuthority('prompt:write')")
    @AuditLog(module = "PROMPT", action = "UPDATE_PROMPT", targetType = "PROMPT_TEMPLATE")
    public ApiResponse<PromptTemplate> update(@PathVariable Long templateId, @RequestBody PromptTemplateService.PromptUpsertReq req) {
        return ApiResponse.ok(promptService.update(templateId, req));
    }

    @DeleteMapping("/{templateId}")
    @PreAuthorize("hasAuthority('prompt:write')")
    @AuditLog(module = "PROMPT", action = "DELETE_PROMPT", targetType = "PROMPT_TEMPLATE")
    public ApiResponse<Void> delete(@PathVariable Long templateId) {
        promptService.delete(templateId);
        return ApiResponse.ok();
    }

    @PostMapping("/{templateId}/dry-run")
    @PreAuthorize("hasAuthority('prompt:write')")
    public ApiResponse<Map<String, Object>> dryRun(@PathVariable Long templateId, @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        Map<String, String> vars = (Map<String, String>) body.getOrDefault("variables", Map.of());
        return ApiResponse.ok(promptService.dryRun(templateId, vars, AuthContext.current().getUserId(),
                body.get("llmModelId") == null ? null : Long.valueOf(body.get("llmModelId").toString())));
    }
}
