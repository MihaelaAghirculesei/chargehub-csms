package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.CreatePaymentIntent;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentIntent;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderError;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The payment intent endpoints of the Stripe API, as the central system calls them.
 *
 * <p>Each answer logs the state of its intent. deploy/check-invariants.sh reads that line as what
 * the provider holds and took, so its wording is part of that check (docs/adr/0033). An answer
 * repeated for an idempotency key logs the same state again, which the check counts once.
 */
@RestController
@RequestMapping(path = "/v1/payment_intents", produces = MediaType.APPLICATION_JSON_VALUE)
class PaymentIntentController {

  private static final Logger log = LoggerFactory.getLogger(PaymentIntentController.class);
  private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

  private final PaymentProvider provider;

  PaymentIntentController(PaymentProvider provider) {
    this.provider = provider;
  }

  @PostMapping
  PaymentIntentJson create(
      @RequestParam MultiValueMap<String, String> params,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) @Nullable String key,
      HttpServletRequest request) {
    // The central system holds an amount and captures it later, in one call: anything else is a
    // request the simulator was not built for.
    if (!"manual".equals(params.getFirst("capture_method"))) {
      throw ProviderError.invalidRequest("capture_method", "Only manual capture is simulated");
    }
    if (!"true".equals(params.getFirst("confirm"))) {
      throw ProviderError.invalidRequest("confirm", "Only confirmation at creation is simulated");
    }
    CreatePaymentIntent create =
        new CreatePaymentIntent(
            amount(required(params, "amount")),
            required(params, "currency").toLowerCase(Locale.ROOT),
            required(params, "customer"),
            required(params, "payment_method"));
    return answer(provider.create(create, key, fingerprint(request, params)));
  }

  @PostMapping("/{id}/capture")
  PaymentIntentJson capture(
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> params,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) @Nullable String key,
      HttpServletRequest request) {
    String amountToCapture = params.getFirst("amount_to_capture");
    return answer(
        provider.capture(
            id,
            amountToCapture == null ? null : amount(amountToCapture),
            key,
            fingerprint(request, params)));
  }

  @PostMapping("/{id}/cancel")
  PaymentIntentJson cancel(
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> params,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) @Nullable String key,
      HttpServletRequest request) {
    return answer(provider.cancel(id, key, fingerprint(request, params)));
  }

  private static PaymentIntentJson answer(PaymentIntent intent) {
    log.info(
        "Payment intent {} is {}, held {}, received {}",
        intent.id(),
        intent.status(),
        intent.amountCapturable(),
        intent.amountReceived());
    return PaymentIntentJson.of(intent);
  }

  private static String required(MultiValueMap<String, String> params, String name) {
    String value = params.getFirst(name);
    if (value == null || value.isBlank()) {
      throw ProviderError.invalidRequest(name, "Missing required param: " + name + ".");
    }
    return value;
  }

  private static long amount(String value) {
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      throw ProviderError.invalidRequest("amount", "Invalid integer: " + value);
    }
  }

  // The path and the sorted parameters: what makes two requests with one key the same request.
  private static String fingerprint(
      HttpServletRequest request, MultiValueMap<String, String> params) {
    return request.getRequestURI() + " " + new TreeMap<>(params);
  }
}
