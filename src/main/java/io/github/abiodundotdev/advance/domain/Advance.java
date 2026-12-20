package io.github.abiodundotdev.advance.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * A merchant cash advance: a lump sum now, repaid automatically as a fixed share (the holdback) of each day's card
 * sales until the total repayable is collected. No fixed instalments: slow days repay less, busy days more.
 */
@Entity
@Table(name = "advances")
public class Advance {
    public enum Status { ACTIVE, REPAID }
    public enum Pace { ON_TRACK, BEHIND, AHEAD }

    @Id
    private UUID id;
    private String merchantId;
    private String currency;
    private BigDecimal amount;
    private BigDecimal factorRate;
    private BigDecimal totalRepayable;
    @Column(precision = 6, scale = 4)
    private BigDecimal holdbackRate;
    private int expectedDays;
    private BigDecimal collected = BigDecimal.ZERO.setScale(2);
    @Enumerated(EnumType.STRING)
    private Status status = Status.ACTIVE;
    private Instant fundedAt;
    private Instant repaidAt;
    /** Merchant id while ACTIVE, null once repaid: a unique index on it allows one active advance per merchant. */
    private String activeMerchant;
    @Version
    private long version;

    protected Advance() {}

    public static Advance fund(String merchantId, String currency, OfferCalculator.Offer offer, Instant now) {
        var a = new Advance();
        a.id = UUID.randomUUID();
        a.merchantId = merchantId;
        a.currency = currency.toUpperCase();
        a.amount = offer.amount();
        a.factorRate = offer.factorRate();
        a.totalRepayable = offer.totalRepayable();
        a.holdbackRate = offer.holdbackRate();
        a.expectedDays = offer.expectedDays();
        a.fundedAt = now;
        a.activeMerchant = merchantId;
        return a;
    }

    /** Takes the holdback share of a settled sale, never more than what is left. Returns the amount collected. */
    public BigDecimal collectFrom(BigDecimal saleAmount, Instant at) {
        if (status != Status.ACTIVE || saleAmount.signum() <= 0) return BigDecimal.ZERO.setScale(2);
        var share = saleAmount.multiply(holdbackRate).setScale(2, RoundingMode.HALF_EVEN).min(remaining());
        collected = collected.add(share);
        if (remaining().signum() == 0) { status = Status.REPAID; repaidAt = at; activeMerchant = null; }
        return share;
    }

    public BigDecimal remaining() { return totalRepayable.subtract(collected); }

    /** What a straight-line repayment over the expected term would have collected by now. */
    public BigDecimal expectedByNow(Instant now) {
        var days = Math.max(0, Duration.between(fundedAt, now).toDays());
        var fraction = BigDecimal.valueOf(Math.min(days, expectedDays)).divide(BigDecimal.valueOf(expectedDays), 6, RoundingMode.HALF_EVEN);
        return totalRepayable.multiply(fraction).setScale(2, RoundingMode.HALF_EVEN);
    }

    /** Collections below 60% of the expected pace after the first 30 days flag the merchant for review. */
    public Pace pace(Instant now) {
        if (status == Status.REPAID) return Pace.ON_TRACK;
        var expected = expectedByNow(now);
        if (Duration.between(fundedAt, now).toDays() < 30 || expected.signum() == 0) return Pace.ON_TRACK;
        var ratio = collected.divide(expected, 4, RoundingMode.HALF_EVEN);
        if (ratio.compareTo(new BigDecimal("0.60")) < 0) return Pace.BEHIND;
        if (ratio.compareTo(new BigDecimal("1.20")) > 0) return Pace.AHEAD;
        return Pace.ON_TRACK;
    }

    public UUID getId() { return id; }
    public String getMerchantId() { return merchantId; }
    public String getCurrency() { return currency; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getFactorRate() { return factorRate; }
    public BigDecimal getTotalRepayable() { return totalRepayable; }
    public BigDecimal getHoldbackRate() { return holdbackRate; }
    public int getExpectedDays() { return expectedDays; }
    public BigDecimal getCollected() { return collected; }
    public Status getStatus() { return status; }
    public Instant getFundedAt() { return fundedAt; }
    public Instant getRepaidAt() { return repaidAt; }
}
