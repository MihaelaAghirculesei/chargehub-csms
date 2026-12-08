package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGatewayException;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Primary;

/**
 * A payment provider that keeps state, which stripe-mock does not. It answers by customer: {@link
 * #DECLINED} is declined, a customer in {@link #OFFLINE} cannot be reached, any other is
 * authorized. Like Stripe, it gives the first answer again for a key it has seen.
 *
 * <p>The state is static so that an application started again in a test sees the same provider.
 */
// Primary, so it replaces the gateway to Stripe in the context that imports it.
@TestConfiguration(proxyBeanMethods = false)
@Primary
public class FakePaymentGateway implements PaymentGateway {

  public static final String DECLINED = "cus_declined";
  public static final Set<String> OFFLINE = ConcurrentHashMap.newKeySet();

  private static final Map<String, Authorization> ANSWERS = new ConcurrentHashMap<>();
  private static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();

  /** How many times a key was sent, answered or not. */
  public static int calls(IdempotencyKey key) {
    AtomicInteger calls = CALLS.get(key.value());
    return calls == null ? 0 : calls.get();
  }

  @Override
  public Authorization authorize(PaymentMethod method, Money amount, IdempotencyKey key) {
    CALLS.computeIfAbsent(key.value(), _ -> new AtomicInteger()).incrementAndGet();
    if (OFFLINE.contains(method.customerId())) {
      throw new PaymentGatewayException("Connection refused", new IllegalStateException());
    }
    return ANSWERS.computeIfAbsent(
        key.value(),
        _ ->
            method.customerId().equals(DECLINED)
                ? new Authorization.Declined("pi_" + key.value(), "insufficient_funds")
                : new Authorization.Authorized("pi_" + key.value()));
  }

  @Override
  public void capture(String paymentId, Money amount, IdempotencyKey key) {
    throw new UnsupportedOperationException("Not needed by the tests yet");
  }

  @Override
  public void cancel(String paymentId, IdempotencyKey key) {
    throw new UnsupportedOperationException("Not needed by the tests yet");
  }
}
