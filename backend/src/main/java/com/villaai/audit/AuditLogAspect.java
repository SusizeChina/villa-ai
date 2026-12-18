package com.villaai.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.auth.AuthContext;
import com.villaai.auth.AuthPrincipal;
import com.villaai.common.SensitiveMasker;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AuditLogAspect {
    private final SysAuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint pjp, AuditLog auditLog) throws Throwable {
        long start = System.currentTimeMillis();
        Object result = null;
        Throwable error = null;
        try {
            result = pjp.proceed();
            return result;
        } catch (Throwable ex) {
            error = ex;
            throw ex;
        } finally {
            try {
                saveLog(pjp, auditLog, result, error, (int) (System.currentTimeMillis() - start));
            } catch (Exception e) {
                log.warn("Failed to persist sys_audit_log: {}", e.getMessage());
            }
        }
    }

    private void saveLog(ProceedingJoinPoint pjp, AuditLog ann, Object result, Throwable error, int latencyMs) {
        AuthPrincipal principal = AuthContext.currentOrNull();
        SysAuditLog entry = new SysAuditLog();
        entry.setOperatorId(principal != null ? principal.getUserId() : 0L);
        entry.setOperatorName(principal != null ? principal.getDisplayName() : "anonymous");
        entry.setModule(ann.module());
        entry.setAction(ann.action());
        entry.setTargetType(ann.targetType());

        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest req = attrs.getRequest();
            entry.setRequestMethod(req.getMethod());
            entry.setRequestUri(req.getRequestURI());
            String xRealIp = req.getHeader("X-Real-IP");
            entry.setClientIp(xRealIp != null && !xRealIp.isBlank() ? xRealIp : req.getRemoteAddr());
        }

        Map<String, Object> argMap = new LinkedHashMap<>();
        Object[] args = pjp.getArgs();
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a == null || a instanceof HttpServletRequest || a instanceof jakarta.servlet.http.HttpServletResponse) {
                continue;
            }
            argMap.put("arg" + i, a);
            if (entry.getTargetId() == null && (a instanceof Long || a instanceof String)) {
                entry.setTargetId(String.valueOf(a));
            }
        }
        entry.setAfterSnapshot(SensitiveMasker.toMaskedJson(objectMapper, argMap));
        entry.setSuccess(error == null ? 1 : 0);
        if (error != null) {
            String msg = error.getMessage();
            entry.setErrorMessage(msg != null && msg.length() > 250 ? msg.substring(0, 250) : msg);
        }
        entry.setLatencyMs(latencyMs);
        entry.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(entry);
    }
}
