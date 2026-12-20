package io.github.abiodundotdev.advance.domain;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How offers are sized and priced, bound from application.yml under "advance.pricing".
 * maxSalesMultiple: the advance can be at most this multiple of average monthly card sales.
 * factorRate: the merchant repays advance x factorRate (a fixed fee, not interest).
 * targetDays: the holdback is set so that, at the merchant's usual sales, the advance is repaid in about this many days.
 */
@ConfigurationProperties("advance.pricing")
public record PricingPolicy(BigDecimal maxSalesMultiple, BigDecimal maxAdvance, BigDecimal factorRate, int targetDays,
                            BigDecimal minHoldback, BigDecimal maxHoldback, int minHistoryDays) {
    public PricingPolicy {
        if (maxSalesMultiple == null) maxSalesMultiple = new BigDecimal("1.0");
        if (maxAdvance == null) maxAdvance = new BigDecimal("20000000");
        if (factorRate == null) factorRate = new BigDecimal("1.12");
        if (targetDays == 0) targetDays = 120;
        if (minHoldback == null) minHoldback = new BigDecimal("0.05");
        if (maxHoldback == null) maxHoldback = new BigDecimal("0.20");
        if (minHistoryDays == 0) minHistoryDays = 90;
    }
}
