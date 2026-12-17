package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/**
 * Answers a refused WebSocket upgrade, and makes it visible: a charge point with a wrong password
 * and a client trying passwords look the same from here (docs/adr/0032).
 */
@Component
class OcppAuthenticationFailures implements AuthenticationEntryPoint, AccessDeniedHandler {

  static final String METRIC = "csms.ocpp.authentication.failures";
  static final String REALM = "OCPP";

  private static final Logger log = LoggerFactory.getLogger(OcppAuthenticationFailures.class);
  private static final String CHARGE_POINT_ID = "chargePointId";

  private final MeterRegistry meters;
  private final BasicAuthenticationEntryPoint challenge = new BasicAuthenticationEntryPoint();

  OcppAuthenticationFailures(MeterRegistry meters) {
    this.meters = meters;
    challenge.setRealmName(REALM);
  }

  /** Answers 401 with a Basic challenge: no credentials, or none that are valid. */
  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
      throws IOException {
    record(
        request,
        exception instanceof BadCredentialsException ? "bad_credentials" : "missing_credentials");
    challenge.commence(request, response, exception);
  }

  /** Answers 403: valid credentials, but of another charge point than the one in the path. */
  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
      throws IOException {
    record(request, "other_charge_point");
    response.sendError(HttpServletResponse.SC_FORBIDDEN);
  }

  private void record(HttpServletRequest request, String reason) {
    meters.counter(METRIC, "reason", reason).increment();
    String path = request.getRequestURI();
    String requested = path.substring(path.lastIndexOf('/') + 1);
    // The id comes from whoever connects: only one the endpoint would accept goes into the log,
    // so a crafted id cannot forge log lines.
    String chargePointId =
        ChargePointIdInterceptor.isValid(requested) ? requested : "(malformed id)";
    log.atWarn()
        .addKeyValue(CHARGE_POINT_ID, chargePointId)
        .addKeyValue("reason", reason)
        .log(
            "Refused the OCPP connection of {} from {}: {}",
            chargePointId,
            request.getRemoteAddr(),
            reason);
  }
}
