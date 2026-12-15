package io.github.mihaelaaghirculesei.csms;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Access tokens for tests, signed with a key made for the test run, so tests need no Keycloak. Only
 * where the keys come from differs from production: the decoder checks the issuer and the audience
 * of the application properties, and the roles go through the same claim.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestAccessTokens {

  // The values of the application properties; a token that drifts from them is refused, so the
  // tests that use it fail.
  public static final String ISSUER = "http://localhost:8180/realms/chargehub";
  public static final String AUDIENCE = "chargehub-api";

  private static final RSAKey KEY = generateKey();

  @Bean
  JwtDecoder testJwtDecoder(OAuth2ResourceServerProperties properties) throws JOSEException {
    OAuth2ResourceServerProperties.Jwt jwt = properties.getJwt();
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(jwt.getIssuerUri()),
            new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD,
                audiences ->
                    audiences != null
                        && audiences.stream().anyMatch(jwt.getAudiences()::contains))));
    return decoder;
  }

  /** A token of a caller with the viewer role. */
  public static String viewer() {
    return withRoles("viewer");
  }

  /** A token of a caller with the operator role, which in the realm includes the viewer role. */
  public static String operator() {
    return withRoles("operator", "viewer");
  }

  public static String withRoles(String... roles) {
    return token(claims -> claims.claim("roles", List.of(roles)));
  }

  /** A valid token of the viewer, with the changes given. */
  public static String token(UnaryOperator<JWTClaimsSet.Builder> changes) {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(AUDIENCE)
            .subject("test-client")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .claim("roles", List.of("viewer"));
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
            changes.apply(claims).build());
    try {
      jwt.sign(new RSASSASigner(KEY));
    } catch (JOSEException e) {
      throw new IllegalStateException("Cannot sign a test token", e);
    }
    return jwt.serialize();
  }

  private static RSAKey generateKey() {
    try {
      return new RSAKeyGenerator(2048).keyID("test").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException("Cannot make a key for test tokens", e);
    }
  }
}
