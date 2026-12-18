package com.villaai.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthPrincipal {
    private Long userId;
    private String username;
    private String displayName;
    private String jti;
    private long tokenExpEpochSec;
    private List<String> roles;
    private List<String> permissions;

    public boolean isAdmin() {
        return roles != null && roles.contains("ADMIN");
    }
}
