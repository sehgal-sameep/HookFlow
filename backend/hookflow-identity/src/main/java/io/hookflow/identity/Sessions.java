package io.hookflow.identity;

import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
class Sessions {
    private static final String ISSUER = "hookflow";
    private static final String AUDIENCE = "hookflow-api";
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Accounts accounts;

    Sessions(@Value("${hookflow.jwt.secret}") String encodedKey, Accounts accounts) {
        byte[] bytes = Base64.getDecoder().decode(encodedKey);
        if (bytes.length != 32) throw new IllegalArgumentException("JWT signing key must contain 32 random bytes");
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        var verifier = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        verifier.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        decoder = verifier;
        this.accounts = accounts;
    }

    String issue(TenantPrincipal user) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(java.util.List.of(AUDIENCE))
                .subject(user.subjectId().toString()).claim("tenant", user.tenantId().toString())
                .issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15))).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    TenantPrincipal resolve(String token) {
        try {
            var jwt = decoder.decode(token);
            if (jwt.getExpiresAt() == null || jwt.getAudience() == null || !jwt.getAudience().contains(AUDIENCE)
                    || jwt.getSubject() == null || jwt.getClaimAsString("tenant") == null) throw invalid();
            return accounts.membership(UUID.fromString(jwt.getClaimAsString("tenant")), UUID.fromString(jwt.getSubject()))
                    .orElseThrow(Sessions::invalid);
        } catch (JwtException | IllegalArgumentException invalidClaims) {
            throw invalid();
        }
    }

    static BadCredentialsException invalid() {
        return new BadCredentialsException("Invalid bearer credential");
    }
}
