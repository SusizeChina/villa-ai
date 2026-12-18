package com.villaai.auth;

import com.villaai.common.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class AuthContext {
    private AuthContext() {}

    public static AuthPrincipal currentOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
            return p;
        }
        return null;
    }

    public static AuthPrincipal current() {
        AuthPrincipal p = currentOrNull();
        if (p == null) {
            throw BusinessException.unauthorized("未登录或登录已过期");
        }
        return p;
    }
}
