package com.villaai.provider;

import com.villaai.audit.AuditLog;
import com.villaai.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/providers")
@RequiredArgsConstructor
public class AdminProviderController {
    private final ProviderService providerService;

    @GetMapping
    @PreAuthorize("hasAuthority('provider:read')")
    public ApiResponse<List<Map<String, Object>>> list() {
        return ApiResponse.ok(providerService.listAllWithModels());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('provider:write')")
    @AuditLog(module = "PROVIDER", action = "CREATE_PROVIDER", targetType = "AI_PROVIDER")
    public ApiResponse<AiProvider> create(@RequestBody ProviderService.ProviderUpsertReq req) {
        AiProvider saved = providerService.createProvider(req);
        saved.setApiKeyEncrypted(null);
        return ApiResponse.ok(saved);
    }

    @PutMapping("/{providerId}")
    @PreAuthorize("hasAuthority('provider:write')")
    @AuditLog(module = "PROVIDER", action = "UPDATE_PROVIDER", targetType = "AI_PROVIDER")
    public ApiResponse<AiProvider> update(@PathVariable Long providerId, @RequestBody ProviderService.ProviderUpsertReq req) {
        AiProvider saved = providerService.updateProvider(providerId, req);
        saved.setApiKeyEncrypted(null);
        return ApiResponse.ok(saved);
    }

    @PostMapping("/{providerId}/test")
    @PreAuthorize("hasAuthority('provider:write')")
    @AuditLog(module = "PROVIDER", action = "TEST_PROVIDER", targetType = "AI_PROVIDER")
    public ApiResponse<Map<String, Object>> test(@PathVariable Long providerId,
                                                 @RequestBody(required = false) ProviderService.TestProviderReq req) {
        return ApiResponse.ok(providerService.testConnection(providerId, req));
    }

    @GetMapping("/{providerId}/remote-models")
    @PreAuthorize("hasAuthority('provider:read')")
    public ApiResponse<List<String>> remoteModels(@PathVariable Long providerId) {
        return ApiResponse.ok(providerService.listRemoteModels(providerId));
    }

    @PostMapping("/remote-models")
    @PreAuthorize("hasAuthority('provider:read')")
    public ApiResponse<List<String>> probeRemoteModels(@RequestBody ProviderService.RemoteModelsReq req) {
        return ApiResponse.ok(providerService.probeRemoteModels(req));
    }
}
