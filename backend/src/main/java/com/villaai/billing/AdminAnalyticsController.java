package com.villaai.billing;

import com.villaai.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/analytics")
@RequiredArgsConstructor
public class AdminAnalyticsController {
    private final BillingService billingService;

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('analytics:read')")
    public ApiResponse<Map<String, Object>> overview(
            @RequestParam(defaultValue = "7") int days,
            @RequestParam(required = false) Long providerId,
            @RequestParam(required = false) Long userId) {
        return ApiResponse.ok(billingService.getAdminOverview(days, providerId, userId));
    }

    @GetMapping("/ledger")
    @PreAuthorize("hasAuthority('analytics:read')")
    public ApiResponse<Map<String, Object>> ledger(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(billingService.getAdminTaskAuditTable(page, size, days));
    }

    @GetMapping("/export-csv")
    @PreAuthorize("hasAuthority('analytics:read')")
    public ResponseEntity<byte[]> exportCsv(@RequestParam(defaultValue = "30") int days) {
        String csv = billingService.exportCsvWithBom(days);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"villa-ai-token-bill.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
