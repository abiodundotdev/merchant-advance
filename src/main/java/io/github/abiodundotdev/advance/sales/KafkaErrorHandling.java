package io.github.abiodundotdev.advance.sales;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Transient failures (database briefly unavailable) are retried with exponential back-off. Poison messages
 * (unreadable JSON, missing fields) skip the retries. Either way, a message that still fails goes to
 * "<topic>.DLT" for an operator instead of blocking the partition.
 */
@Configuration
public class KafkaErrorHandling {
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        var backOff = new ExponentialBackOff(500, 2.0);
        backOff.setMaxElapsedTime(10_000);
        var handler = new DefaultErrorHandler(new DeadLetterPublishingRecoverer(template), backOff);
        handler.addNotRetryableExceptions(JsonProcessingException.class, SalesConsumer.InvalidSaleException.class);
        return handler;
    }
}
