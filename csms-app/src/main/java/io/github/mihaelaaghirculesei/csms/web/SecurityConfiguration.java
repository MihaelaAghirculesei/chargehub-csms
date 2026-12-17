package io.github.mihaelaaghirculesei.csms.web;

import static org.springframework.security.config.Customizer.withDefaults;

import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what, see docs/adr/0029. The API needs a valid access token for every request, and
 * each endpoint states the role it needs with {@code @PreAuthorize}, next to its code.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

  private static final String PROTECTED_RESOURCE_METADATA = "/.well-known/oauth-protected-resource";

  @Bean
  @Order(1)
  SecurityFilterChain api(
      HttpSecurity http, ProblemSecurityHandler problems, OAuth2ResourceServerProperties properties)
      throws Exception {
    String issuer = properties.getJwt().getIssuerUri();
    // The metadata of the API (RFC 9728) says which issuer its tokens come from. The bearer
    // challenge of the API links to it, and only the filters of this chain serve it.
    return http.securityMatcher("/api/**", PROTECTED_RESOURCE_METADATA)
        .authorizeHttpRequests(requests ->
            requests
                .requestMatchers(PROTECTED_RESOURCE_METADATA)
                .permitAll()
                .anyRequest()
                .authenticated())
        .oauth2ResourceServer(server ->
            server
                .jwt(withDefaults())
                .protectedResourceMetadata(metadata ->
                    metadata.protectedResourceMetadataCustomizer(resource -> {
                      if (issuer != null) {
                        resource.authorizationServer(issuer);
                      }
                    }))
                .authenticationEntryPoint(problems)
                .accessDeniedHandler(problems))
        // Every request carries its token, so the API keeps no session and sets no cookie.
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // CSRF abuses the cookies a browser sends by itself. A bearer token is never sent that way.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
        .build();
  }

  /**
   * Everything else proves who it is in its own way, or is public: Stripe signs its webhooks, and
   * the health probes and the API documentation are open. Charging stations have a chain of their
   * own, with order 2, in the ocpp module (docs/adr/0032).
   */
  @Bean
  @Order(3)
  SecurityFilterChain rest(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // Stripe posts without any cookie, and the signature proves where the request comes from.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/webhooks/**"))
        .build();
  }
}
