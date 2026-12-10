package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.CreatePaymentIntent;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderError;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The payment intent endpoints of the Stripe API, as the central system calls them. */
@RestController
@RequestMapping(path = "/v1/payment_intents", produces = MediaType.APPLICATION_JSON_VALUE)
class PaymentIntentController {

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
    return PaymentIntentJson.of(provider.create(create, key, fingerprint(request, params)));
  }

  @PostMapping("/{id}/capture")
  PaymentIntentJson capture(
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> params,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) @Nullable String key,
      HttpServletRequest request) {
    String amountToCapture = params.getFirst("amount_to_capture");
    return PaymentIntentJson.of(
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
    return PaymentIntentJson.of(provider.cancel(id, key, fingerprint(request, params)));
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
