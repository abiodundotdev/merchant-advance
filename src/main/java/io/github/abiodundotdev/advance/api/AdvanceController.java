package io.github.abiodundotdev.advance.api;

import io.github.abiodundotdev.advance.domain.Advance;
import io.github.abiodundotdev.advance.domain.OfferCalculator;
import io.github.abiodundotdev.advance.sales.AdvanceService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class AdvanceController {
    public record OfferRequest(@NotEmpty List<@NotNull @DecimalMin("0") BigDecimal> dailySales, @DecimalMin("1") BigDecimal requestedAmount) {}
    public record FundRequest(@NotBlank String merchantId, @NotBlank @Size(min = 3, max = 3) String currency,
                              @NotEmpty List<@NotNull @DecimalMin("0") BigDecimal> dailySales, @DecimalMin("1") BigDecimal requestedAmount) {}
    public record AdvanceView(UUID id, String merchantId, String currency, BigDecimal amount, BigDecimal factorRate, BigDecimal totalRepayable,
                              BigDecimal holdbackRate, int expectedDays, BigDecimal collected, BigDecimal remaining, BigDecimal expectedByNow,
                              Advance.Pace pace, Advance.Status status, Instant fundedAt, Instant repaidAt) {
        static AdvanceView of(Advance a, Instant now) {
            return new AdvanceView(a.getId(), a.getMerchantId(), a.getCurrency(), a.getAmount(), a.getFactorRate(), a.getTotalRepayable(),
                    a.getHoldbackRate(), a.getExpectedDays(), a.getCollected(), a.remaining(), a.expectedByNow(now), a.pace(now),
                    a.getStatus(), a.getFundedAt(), a.getRepaidAt());
        }
    }
    public record RemittanceView(String saleEventId, BigDecimal saleAmount, BigDecimal collected, Instant settledAt) {}

    private final AdvanceService service;
    private final Clock clock;

    public AdvanceController(AdvanceService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @PostMapping("/offers")
    public OfferCalculator.Offer offer(@Valid @RequestBody OfferRequest r) { return service.quote(r.dailySales(), r.requestedAmount()); }

    @PostMapping("/advances")
    public ResponseEntity<AdvanceView> fund(@Valid @RequestBody FundRequest r) {
        var a = service.fund(r.merchantId(), r.currency(), r.dailySales(), r.requestedAmount());
        return ResponseEntity.created(URI.create("/advances/" + a.getId())).body(AdvanceView.of(a, clock.instant()));
    }

    @GetMapping("/advances/{id}")
    public AdvanceView get(@PathVariable UUID id) { return AdvanceView.of(service.get(id), clock.instant()); }

    @GetMapping("/advances/{id}/remittances")
    public List<RemittanceView> remittances(@PathVariable UUID id) {
        return service.remittances(id).stream().map(r -> new RemittanceView(r.getSaleEventId(), r.getSaleAmount(), r.getCollected(), r.getSettledAt())).toList();
    }
}
