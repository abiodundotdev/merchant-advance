package io.github.abiodundotdev.advance;

import static org.assertj.core.api.Assertions.*;

import io.github.abiodundotdev.advance.domain.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AdvanceDomainTest {
    private static final PricingPolicy POLICY = new PricingPolicy(null, null, null, 0, null, null, 0);
    private static final Instant T0 = Instant.parse("2026-02-01T00:00:00Z");

    static List<BigDecimal> days(int n, String amount) { return Collections.nCopies(n, new BigDecimal(amount)); }

    @Test
    void offer_is_capped_at_a_month_of_sales_and_priced_to_repay_in_the_target_term() {
        var offer = OfferCalculator.size(days(90, "100000"), null, POLICY);
        assertThat(offer.amount()).isEqualByComparingTo("3000000");        // 30 days x 100,000
        assertThat(offer.totalRepayable()).isEqualByComparingTo("3360000"); // factor 1.12
        assertThat(offer.holdbackRate()).isEqualByComparingTo("0.2000");    // 3.36m / (100k x 120) = 28%, capped at 20%
        assertThat(offer.expectedDays()).isEqualTo(168);
    }

    @Test
    void smaller_request_gets_a_lower_holdback_within_the_band() {
        var offer = OfferCalculator.size(days(120, "100000"), new BigDecimal("500000"), POLICY);
        assertThat(offer.amount()).isEqualByComparingTo("500000");
        assertThat(offer.holdbackRate()).isEqualByComparingTo("0.0500"); // 560k / 12m = 4.7%, raised to the 5% floor
    }

    @Test
    void short_or_irregular_history_is_declined() {
        assertThatThrownBy(() -> OfferCalculator.size(days(30, "1000"), null, POLICY)).isInstanceOf(AdvanceRuleException.class);
        var patchy = IntStream.range(0, 100).mapToObj(i -> i % 2 == 0 ? BigDecimal.ZERO : new BigDecimal("1000")).toList();
        assertThatThrownBy(() -> OfferCalculator.size(patchy, null, POLICY)).hasMessageContaining("irregular");
    }

    @Test
    void holdback_collects_a_share_of_each_sale_and_stops_at_the_total() {
        var offer = new OfferCalculator.Offer(new BigDecimal("10000.00"), new BigDecimal("1.10"), new BigDecimal("11000.00"),
                new BigDecimal("0.1000"), new BigDecimal("2000.00"), 55);
        var a = Advance.fund("m-1", "ngn", offer, T0);
        assertThat(a.collectFrom(new BigDecimal("2500.00"), T0)).isEqualByComparingTo("250.00");
        assertThat(a.collectFrom(new BigDecimal("1000000.00"), T0)).isEqualByComparingTo("10750.00"); // only what is left
        assertThat(a.getStatus()).isEqualTo(Advance.Status.REPAID);
        assertThat(a.collectFrom(new BigDecimal("500.00"), T0)).isEqualByComparingTo("0");
    }

    @Test
    void pace_flags_merchants_collecting_well_below_plan() {
        var offer = new OfferCalculator.Offer(new BigDecimal("10000.00"), new BigDecimal("1.10"), new BigDecimal("11000.00"),
                new BigDecimal("0.1000"), new BigDecimal("2000.00"), 100);
        var a = Advance.fund("m-2", "NGN", offer, T0);
        assertThat(a.pace(T0.plus(10, ChronoUnit.DAYS))).isEqualTo(Advance.Pace.ON_TRACK); // too early to judge
        assertThat(a.expectedByNow(T0.plus(50, ChronoUnit.DAYS))).isEqualByComparingTo("5500.00");
        a.collectFrom(new BigDecimal("20000"), T0);                                        // 2,000 collected
        assertThat(a.pace(T0.plus(50, ChronoUnit.DAYS))).isEqualTo(Advance.Pace.BEHIND);
    }
}
