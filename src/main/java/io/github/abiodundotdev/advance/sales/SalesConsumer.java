package io.github.abiodundotdev.advance.sales;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes settled card sales. Messages are keyed by merchant id upstream, so one merchant's sales arrive in order on
 * one partition. Offsets are committed after the database transaction, so a crash means redelivery, which the
 * remittance's unique event id absorbs.
 */
@Component
public class SalesConsumer {
    private static final Logger log = LoggerFactory.getLogger(SalesConsumer.class);
    private final AdvanceService service;
    private final ObjectMapper json;

    public SalesConsumer(AdvanceService service, ObjectMapper json) {
        this.service = service;
        this.json = json;
    }

    @KafkaListener(topics = "${advance.sales-topic:card.sales-settled}", groupId = "merchant-advance", concurrency = "${advance.consumers:3}")
    public AdvanceService.SaleOutcome onMessage(String payload) throws JsonProcessingException {
        var sale = json.readValue(payload, SaleSettled.class);
        if (sale.eventId() == null || sale.merchantId() == null || sale.amount() == null || sale.settledAt() == null)
            throw new InvalidSaleException("Sale event is missing required fields: " + payload);
        var outcome = service.applySale(sale);
        log.debug("Sale {} for merchant {}: {}", sale.eventId(), sale.merchantId(), outcome);
        return outcome;
    }

    public static class InvalidSaleException extends RuntimeException {
        public InvalidSaleException(String m) { super(m); }
    }
}
