package com.villaai.auth;

import com.villaai.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

@Service
public class JwtTokenService {
    private final SecretKey key;
    private final long accessTtlSec;
    private final long refreshTtlSec;

    public JwtTokenService(AppProperties props) {
        this.key = buildKey(props.getJwt().getSecret());
        this.accessTtlSec = props.getJwt().getAccessTtlSeconds();
        this.refreshTtlSec = props.getJwt().getRefreshTtlSeconds();
    }

    private SecretKey buildKey(String secret) {
        try {
            byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
            if (bytes.length < 32) {
                bytes = MessageDigest.getInstance("SHA-256").digest(bytes);
            }
            return Keys.hmacShaKeyFor(bytes);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot init JWT secret key", e);
        }
    }

    public record IssuedTokens(String accessToken, String refreshToken, String refreshJti, long expiresInSec) {}

    public IssuedTokens issue(SysUser user, List<String> roles, boolean rememberMe) {
        Instant now = Instant.now();
        String accessJti = UUID.randomUUID().toString();
        String refreshJti = UUID.randomUUID().toString();
        long rTtl = rememberMe ? refreshTtlSec : accessTtlSec * 2;

        String accessToken = Jwts.builder()
                .id(accessJti)
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("displayName", user.getDisplayName())
                .claim("roles", roles)
                .claim("typ", "access")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessTtlSec)))
                .signWith(key)
                .compact();

        String refreshToken = Jwts.builder()
                .id(refreshJti)
                .subject(String.valueOf(user.getId()))
                .claim("typ", "refresh")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(rTtl)))
                .signWith(key)
                .compact();

        return new IssuedTokens(accessToken, refreshToken, refreshJti, accessTtlSec);
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
