package io.github.abiodundotdev.advance;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.github.abiodundotdev.advance.domain.AdvanceRuleException;
import io.github.abiodundotdev.advance.outbox.OutboxRelay;
import io.github.abiodundotdev.advance.sales.AdvanceService;
import io.github.abiodundotdev.advance.sales.SaleSettled;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyTest {
    @Autowired AdvanceService service;
    @Autowired OutboxRelay relay;
    @MockitoBean KafkaTemplate<String, String> kafka;

    private static final java.util.List<BigDecimal> HISTORY = Collections.nCopies(90, new BigDecimal("50000"));

    private static <T> int race(int threads, Callable<T> task) throws Exception {
        var pool = Executors.newFixedThreadPool(threads);
        var start = new CountDownLatch(1);
        var ok = new AtomicInteger();
        var futures = new ArrayList<Future<?>>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try { task.call(); ok.incrementAndGet(); } catch (AdvanceRuleException expected) { }
                return null;
            }));
        }
        start.countDown();
        for (var f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        return ok.get();
    }

    @Test
    void parallel_funding_requests_create_exactly_one_active_advance() throws Exception {
        assertThat(race(8, () -> service.fund("m-race", "NGN", HISTORY, new BigDecimal("100000")))).isEqualTo(1);
    }

    @Test
    void parallel_sales_for_one_merchant_never_over_collect() throws Exception {
        var a = service.fund("m-sales", "NGN", HISTORY, new BigDecimal("100000")); // repayable 112,000, holdback 5%
        var n = new AtomicInteger();
        // 40 sales of 100,000 would collect 200,000 at 5%: the row lock must stop exactly at 112,000.
        race(40, () -> service.applySale(new SaleSettled("s-" + n.incrementAndGet(), "m-sales", new BigDecimal("100000"), "NGN", Instant.parse("2026-03-01T10:00:00Z"))));
        var after = service.get(a.getId());
        assertThat(after.getCollected()).isEqualByComparingTo("112000.00");
        assertThat(after.getStatus().name()).isEqualTo("REPAID");
        assertThat(service.remittances(a.getId()).stream().map(r -> r.getCollected()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("112000.00");
    }

    @Test
    @SuppressWarnings("unchecked")
    void events_are_published_keyed_by_merchant() {
        service.fund("m-pub", "NGN", HISTORY, new BigDecimal("100000"));
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        assertThat(relay.publishPending()).isGreaterThanOrEqualTo(1);
        verify(kafka, atLeastOnce()).send(argThat((ProducerRecord<String, String> r) -> r.key().equals("m-pub")));
    }
}
