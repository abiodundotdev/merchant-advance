package io.github.abiodundotdev.advance.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One collection from one settled sale. The unique sale event id makes Kafka redelivery harmless. */
@Entity
@Table(name = "remittances")
public class Remittance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true, nullable = false)
    private String saleEventId;
    private UUID advanceId;
    private String merchantId;
    private BigDecimal saleAmount;
    private BigDecimal collected;
    private Instant settledAt;

    protected Remittance() {}

    public Remittance(String saleEventId, UUID advanceId, String merchantId, BigDecimal saleAmount, BigDecimal collected, Instant settledAt) {
        this.saleEventId = saleEventId;
        this.advanceId = advanceId;
        this.merchantId = merchantId;
        this.saleAmount = saleAmount;
        this.collected = collected;
        this.settledAt = settledAt;
    }

    public String getSaleEventId() { return saleEventId; }
    public BigDecimal getSaleAmount() { return saleAmount; }
    public BigDecimal getCollected() { return collected; }
    public Instant getSettledAt() { return settledAt; }
}
