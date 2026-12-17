package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import java.util.Objects;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Charge points prove their id with HTTP Basic credentials when they open the WebSocket: security
 * profile 1 of OCPP, see docs/adr/0032.
 */
@Configuration(proxyBeanMethods = false)
class OcppSecurityConfiguration {

  private static final String CHARGE_POINT = "charge_point";
  private static final String ID = "chargePointId";

  // After the chain of the API and before the one that leaves the rest open, see the web module.
  @Bean
  @Order(2)
  SecurityFilterChain ocpp(
      HttpSecurity http, ChargePointCredentials credentials, OcppAuthenticationFailures failures)
      throws Exception {
    return http.securityMatcher("/ocpp/**")
        .authorizeHttpRequests(requests ->
            requests
                .requestMatchers("/ocpp/{" + ID + "}")
                .access(
                    AuthorizationManagers.allOf(
                        AuthorityAuthorizationManager.hasRole(CHARGE_POINT), ownId()))
                .anyRequest()
                .denyAll())
        // The manager of this chain only: the API knows no passwords, only access tokens.
        .authenticationManager(authenticationManager(credentials))
        .httpBasic(basic ->
            basic.realmName(OcppAuthenticationFailures.REALM).authenticationEntryPoint(failures))
        .exceptionHandling(exceptions ->
            exceptions.authenticationEntryPoint(failures).accessDeniedHandler(failures))
        // A charge point sends its credentials with each upgrade, so nothing is kept in between.
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .build();
  }

  /**
   * Checks the password against the stored hash. A charge point without credentials is refused like
   * a wrong password, and after the same work, so the time does not tell which ids exist.
   */
  static AuthenticationManager authenticationManager(ChargePointCredentials credentials) {
    UserDetailsService chargePoints =
        id ->
            credentials
                .passwordHash(id)
                .map(hash -> User.withUsername(id).password(hash).roles(CHARGE_POINT).build())
                .orElseThrow(() -> new UsernameNotFoundException("No credentials for " + id));
    DaoAuthenticationProvider provider = new DaoAuthenticationProvider(chargePoints);
    // Reads the algorithm from the prefix of the hash, so a stronger one can be added later.
    provider.setPasswordEncoder(PasswordEncoderFactories.createDelegatingPasswordEncoder());
    return new ProviderManager(provider);
  }

  // The user name of Basic credentials is the charge point id; it must be the id in the path.
  private static AuthorizationManager<RequestAuthorizationContext> ownId() {
    return (authentication, context) ->
        new AuthorizationDecision(
            Objects.equals(authentication.get().getName(), context.getVariables().get(ID)));
  }
}
