package io.hookflow.identity;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SessionsTest {
    private final byte[] secret = new SecureRandom().generateSeed(32);
    private final Accounts accounts = mock(Accounts.class);
    private final Sessions sessions = new Sessions(Base64.getEncoder().encodeToString(secret), accounts);

    @Test
    void rejectsExpiredTokenBeforeDatabaseAccess() {
        assertRejected("hookflow-api", Instant.now().minusSeconds(120), secret);
    }

    @Test
    void rejectsTokenForAnotherAudience() {
        assertRejected("another-service", Instant.now().plusSeconds(900), secret);
    }

    @Test
    void rejectsTokenSignedWithAnotherKey() {
        assertRejected("hookflow-api", Instant.now().plusSeconds(900), new SecureRandom().generateSeed(32));
    }

    private void assertRejected(String audience, Instant expiry, byte[] key) {
        var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(key, "HmacSHA256")));
        var claims = JwtClaimsSet.builder().issuer("hookflow").audience(List.of(audience))
                .subject(UUID.randomUUID().toString()).claim("tenant", UUID.randomUUID().toString())
                .issuedAt(expiry.minusSeconds(900)).expiresAt(expiry).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        assertThrows(BadCredentialsException.class, () -> sessions.resolve(token));
        verifyNoInteractions(accounts);
    }
}
