package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGatewayException;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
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
  private static final Set<String> DONE = ConcurrentHashMap.newKeySet();
  private static final Map<String, List<Money>> CAPTURES = new ConcurrentHashMap<>();
  private static final Map<String, AtomicInteger> CANCELS = new ConcurrentHashMap<>();

  /** How many times a key was sent, answered or not. */
  public static int calls(IdempotencyKey key) {
    AtomicInteger calls = CALLS.get(key.value());
    return calls == null ? 0 : calls.get();
  }

  /** Every amount taken from the card of a payment: a key sent again takes nothing more. */
  public static List<Money> captures(String paymentId) {
    return List.copyOf(CAPTURES.getOrDefault(paymentId, List.of()));
  }

  /** How many times the hold of a payment was given back: a key sent again gives nothing more. */
  public static int cancels(String paymentId) {
    AtomicInteger cancels = CANCELS.get(paymentId);
    return cancels == null ? 0 : cancels.get();
  }

  @Override
  public Authorization authorize(PaymentMethod method, Money amount, IdempotencyKey key) {
    call(key, method.customerId());
    return ANSWERS.computeIfAbsent(
        key.value(),
        _ ->
            method.customerId().equals(DECLINED)
                ? new Authorization.Declined("pi_" + key.value(), "insufficient_funds")
                : new Authorization.Authorized("pi_" + key.value()));
  }

  @Override
  public void capture(String paymentId, Money amount, IdempotencyKey key) {
    call(key, paymentId);
    if (DONE.add(key.value())) {
      CAPTURES.computeIfAbsent(paymentId, _ -> new CopyOnWriteArrayList<>()).add(amount);
    }
  }

  @Override
  public void cancel(String paymentId, IdempotencyKey key) {
    call(key, paymentId);
    if (DONE.add(key.value())) {
      CANCELS.computeIfAbsent(paymentId, _ -> new AtomicInteger()).incrementAndGet();
    }
  }

  private static void call(IdempotencyKey key, String party) {
    CALLS.computeIfAbsent(key.value(), _ -> new AtomicInteger()).incrementAndGet();
    if (OFFLINE.contains(party)) {
      throw new PaymentGatewayException("Connection refused", new IllegalStateException());
    }
  }
}
