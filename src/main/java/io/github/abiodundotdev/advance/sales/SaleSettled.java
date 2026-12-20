package io.github.abiodundotdev.advance.sales;

import java.math.BigDecimal;
import java.time.Instant;

/** Event from the card-acquiring platform when a merchant's card sale settles. */
public record SaleSettled(String eventId, String merchantId, BigDecimal amount, String currency, Instant settledAt) {}
