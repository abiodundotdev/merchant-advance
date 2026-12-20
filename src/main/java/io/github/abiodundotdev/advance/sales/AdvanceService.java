package io.github.abiodundotdev.advance.sales;

import io.github.abiodundotdev.advance.domain.*;
import io.github.abiodundotdev.advance.outbox.OutboxWriter;
import java.util.Map;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdvanceService {
    public enum SaleOutcome { COLLECTED, DUPLICATE, NO_ACTIVE_ADVANCE, CURRENCY_MISMATCH }

    private final Repositories.Advances advances;
    private final Repositories.Remittances remittances;
    private final PricingPolicy policy;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final OutboxWriter outbox;

    public AdvanceService(Repositories.Advances advances, Repositories.Remittances remittances, PricingPolicy policy, Clock clock,
                          MeterRegistry metrics, OutboxWriter outbox) {
        this.outbox = outbox;
        this.advances = advances;
        this.remittances = remittances;
        this.policy = policy;
        this.clock = clock;
        this.metrics = metrics;
    }

    public OfferCalculator.Offer quote(List<BigDecimal> dailySales, BigDecimal requested) {
        return OfferCalculator.size(dailySales, requested, policy);
    }

    /**
     * One active advance per merchant: a second one would split the same sales between two holdbacks. The check is
     * backed by a partial unique index in the database, so two parallel requests cannot both pass it.
     */
    @Transactional
    public Advance fund(String merchantId, String currency, List<BigDecimal> dailySales, BigDecimal requested) {
        if (advances.existsByMerchantIdAndStatus(merchantId, Advance.Status.ACTIVE))
            throw new AdvanceRuleException("Merchant already has an active advance.");
        Advance advance;
        try {
            advance = advances.saveAndFlush(Advance.fund(merchantId, currency, quote(dailySales, requested), clock.instant()));
        } catch (org.springframework.dao.DataIntegrityViolationException raced) {
            throw new AdvanceRuleException("Merchant already has an active advance.");
        }
        outbox.write(merchantId, "AdvanceFunded", Map.of("advanceId", advance.getId(), "merchantId", merchantId, "amount", advance.getAmount(),
                "totalRepayable", advance.getTotalRepayable(), "holdbackRate", advance.getHoldbackRate(), "currency", advance.getCurrency()));
        metrics.counter("advance.funded").increment();
        return advance;
    }

    /**
     * Applies one settled sale. The advance row is locked for the transaction, and the remittance's unique sale
     * event id means a redelivered Kafka message changes nothing.
     */
    @Transactional
    public SaleOutcome applySale(SaleSettled sale) {
        if (remittances.existsBySaleEventId(sale.eventId())) { metrics.counter("advance.sales.duplicate").increment(); return SaleOutcome.DUPLICATE; }
        var advance = advances.lockActiveFor(sale.merchantId()).orElse(null);
        if (advance == null) return SaleOutcome.NO_ACTIVE_ADVANCE;
        if (!advance.getCurrency().equalsIgnoreCase(sale.currency())) return SaleOutcome.CURRENCY_MISMATCH;
        var collected = advance.collectFrom(sale.amount(), sale.settledAt());
        remittances.save(new Remittance(sale.eventId(), advance.getId(), sale.merchantId(), sale.amount(), collected, sale.settledAt()));
        outbox.write(sale.merchantId(), "RemittanceCollected", Map.of("advanceId", advance.getId(), "saleEventId", sale.eventId(),
                "collected", collected, "remaining", advance.remaining()));
        metrics.counter("advance.collected.count").increment();
        if (advance.getStatus() == Advance.Status.REPAID) {
            outbox.write(sale.merchantId(), "AdvanceRepaid", Map.of("advanceId", advance.getId(), "repaidAt", advance.getRepaidAt()));
            metrics.counter("advance.repaid").increment();
        }
        return SaleOutcome.COLLECTED;
    }

    @Transactional(readOnly = true)
    public Advance get(UUID id) {
        return advances.findById(id).orElseThrow(() -> new AdvanceNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Remittance> remittances(UUID id) {
        get(id);
        return remittances.findByAdvanceIdOrderBySettledAtAsc(id);
    }

    public static class AdvanceNotFoundException extends RuntimeException {
        public AdvanceNotFoundException(UUID id) { super("Advance " + id + " not found."); }
    }
}
