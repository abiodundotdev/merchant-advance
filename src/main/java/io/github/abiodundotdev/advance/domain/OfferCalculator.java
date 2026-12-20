package io.github.abiodundotdev.advance.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Sizes an offer from the merchant's settled card sales history. Pure function: no database, easy to test. */
public final class OfferCalculator {
    private OfferCalculator() {}

    public record Offer(BigDecimal amount, BigDecimal factorRate, BigDecimal totalRepayable, BigDecimal holdbackRate,
                        BigDecimal averageDailySales, int expectedDays) {}

    public static Offer size(List<BigDecimal> dailySales, BigDecimal requested, PricingPolicy policy) {
        if (dailySales.size() < policy.minHistoryDays())
            throw new AdvanceRuleException("At least " + policy.minHistoryDays() + " days of sales history are needed.");
        var activeDays = dailySales.stream().filter(s -> s.signum() > 0).count();
        if (activeDays < dailySales.size() * 0.6)
            throw new AdvanceRuleException("Sales are too irregular: trading on fewer than 60% of days.");

        var total = dailySales.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        var avgDaily = total.divide(BigDecimal.valueOf(dailySales.size()), 2, RoundingMode.HALF_EVEN);
        var monthly = avgDaily.multiply(BigDecimal.valueOf(30));
        var cap = monthly.multiply(policy.maxSalesMultiple()).min(policy.maxAdvance()).setScale(-3, RoundingMode.DOWN);
        var amount = (requested == null ? cap : requested.min(cap)).setScale(2, RoundingMode.HALF_EVEN);
        if (amount.signum() <= 0) throw new AdvanceRuleException("Sales are too low for an advance.");

        var repayable = amount.multiply(policy.factorRate()).setScale(2, RoundingMode.HALF_EVEN);
        // Holdback that repays in targetDays at average sales, kept within the policy band.
        var holdback = repayable.divide(avgDaily.multiply(BigDecimal.valueOf(policy.targetDays())), 4, RoundingMode.UP)
                .max(policy.minHoldback()).min(policy.maxHoldback());
        var expectedDays = repayable.divide(avgDaily.multiply(holdback), 0, RoundingMode.UP).intValue();
        return new Offer(amount, policy.factorRate(), repayable, holdback, avgDaily, expectedDays);
    }
}
