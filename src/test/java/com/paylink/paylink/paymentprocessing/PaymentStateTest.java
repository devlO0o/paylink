package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.paymentprocessing.PaymentStatus.COMPLETED;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.FAILED;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.FUNDS_HELD;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.INITIATED;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.REFUNDED;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.REJECTED;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.SENT_TO_BILLER;
import static com.paylink.paylink.paymentprocessing.PaymentStatus.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Tries all 8 states with all 7 events: 9 transitions are allowed, the other 47 are not. */
class PaymentStateTest {

  enum Event {
    HOLD_FUNDS(Payment::holdFunds),
    REJECT(payment -> payment.reject("reason")),
    SEND_TO_BILLER(Payment::sendToBiller),
    CONFIRM(payment -> payment.confirm("biller-ref")),
    REFUSE(payment -> payment.refuse("reason")),
    TIMEOUT(Payment::timeout),
    REFUND(Payment::refund);

    private final Consumer<Payment> action;

    Event(Consumer<Payment> action) {
      this.action = action;
    }

    void fire(Payment payment) {
      action.accept(payment);
    }
  }

  /** The 9 allowed transitions: from, event, to. */
  private static final Map<PaymentStatus, Map<Event, PaymentStatus>> ALLOWED = Map.of(
      INITIATED, Map.of(Event.HOLD_FUNDS, FUNDS_HELD, Event.REJECT, REJECTED),
      FUNDS_HELD, Map.of(Event.SEND_TO_BILLER, SENT_TO_BILLER),
      SENT_TO_BILLER, Map.of(
          Event.CONFIRM, COMPLETED, Event.REFUSE, FAILED, Event.TIMEOUT, UNKNOWN),
      UNKNOWN, Map.of(Event.CONFIRM, COMPLETED, Event.REFUSE, FAILED),
      FAILED, Map.of(Event.REFUND, REFUNDED));

  /** The events that bring a new payment to each state. */
  private static final Map<PaymentStatus, List<Event>> PATH_TO = Map.of(
      INITIATED, List.of(),
      FUNDS_HELD, List.of(Event.HOLD_FUNDS),
      REJECTED, List.of(Event.REJECT),
      SENT_TO_BILLER, List.of(Event.HOLD_FUNDS, Event.SEND_TO_BILLER),
      UNKNOWN, List.of(Event.HOLD_FUNDS, Event.SEND_TO_BILLER, Event.TIMEOUT),
      COMPLETED, List.of(Event.HOLD_FUNDS, Event.SEND_TO_BILLER, Event.CONFIRM),
      FAILED, List.of(Event.HOLD_FUNDS, Event.SEND_TO_BILLER, Event.REFUSE),
      REFUNDED, List.of(Event.HOLD_FUNDS, Event.SEND_TO_BILLER, Event.REFUSE, Event.REFUND));

  static Stream<Arguments> everyStateWithEveryEvent() {
    return Arrays.stream(PaymentStatus.values()).flatMap(from ->
        Arrays.stream(Event.values()).map(event -> Arguments.of(from, event)));
  }

  @ParameterizedTest(name = "{0} + {1}")
  @MethodSource("everyStateWithEveryEvent")
  void onlyTheAllowedTransitionsWork(PaymentStatus from, Event event) {
    Payment payment = new Payment();
    PATH_TO.get(from).forEach(step -> step.fire(payment));
    assertThat(payment.getStatus()).isEqualTo(from);

    PaymentStatus to = ALLOWED.getOrDefault(from, Map.of()).get(event);

    if (to != null) {
      event.fire(payment);
      assertThat(payment.getStatus()).isEqualTo(to);
    } else {
      assertThatThrownBy(() -> event.fire(payment))
          .isInstanceOf(IllegalTransitionException.class);
      assertThat(payment.getStatus()).isEqualTo(from);
    }
  }
}
