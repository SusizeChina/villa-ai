package com.villaai.auth;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenService jwtTokenService;
    private final RbacService rbacService;
    private final StringRedisTemplate redis;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            try {
                Claims claims = jwtTokenService.parseClaims(token);
                if (!"access".equals(claims.get("typ", String.class))) {
                    chain.doFilter(request, response);
                    return;
                }
                String jti = claims.getId();
                Long userId = Long.parseLong(claims.getSubject());

                // 检查单 Token 吊销黑名单 & 管理员禁用踢人标志
                if (Boolean.TRUE.equals(redis.hasKey("villa:auth:blacklist:" + jti))
                        || Boolean.TRUE.equals(redis.hasKey("villa:auth:disabled:" + userId))) {
                    chain.doFilter(request, response);
                    return;
                }

                RbacService.UserAuthz authz = rbacService.loadUserAuthz(userId);
                List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                for (String role : authz.roles()) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
                }
                for (String perm : authz.permissions()) {
                    authorities.add(new SimpleGrantedAuthority(perm));
                }

                AuthPrincipal principal = AuthPrincipal.builder()
                        .userId(userId)
                        .username(claims.get("username", String.class))
                        .displayName(claims.get("displayName", String.class))
                        .jti(jti)
                        .tokenExpEpochSec(claims.getExpiration().toInstant().getEpochSecond())
                        .roles(authz.roles())
                        .permissions(authz.permissions())
                        .build();

                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(principal, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
