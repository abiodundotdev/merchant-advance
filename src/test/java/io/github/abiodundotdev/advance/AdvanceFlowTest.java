package io.github.abiodundotdev.advance;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.abiodundotdev.advance.sales.AdvanceService.SaleOutcome;
import io.github.abiodundotdev.advance.sales.SalesConsumer;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdvanceFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SalesConsumer consumer;
    @MockitoBean KafkaTemplate<String, String> kafka;

    private String history(String perDay) { return String.join(",", Collections.nCopies(90, perDay)); }

    private String fund(String merchant, String requested) throws Exception {
        var body = "{\"merchantId\":\"%s\",\"currency\":\"NGN\",\"dailySales\":[%s],\"requestedAmount\":%s}".formatted(merchant, history("50000"), requested);
        var res = mvc.perform(post("/advances").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return json.readTree(res.getResponse().getContentAsString()).at("/id").asText();
    }

    private String sale(String id, String merchant, String amount) {
        return "{\"eventId\":\"%s\",\"merchantId\":\"%s\",\"amount\":%s,\"currency\":\"NGN\",\"settledAt\":\"2026-03-01T12:00:00Z\"}".formatted(id, merchant, amount);
    }

    @Test
    void sales_events_repay_the_advance_and_redelivery_changes_nothing() throws Exception {
        var id = fund("m-100", "100000"); // repayable 112,000, holdback 5% floor
        assertThat(consumer.onMessage(sale("s-1", "m-100", "200000"))).isEqualTo(SaleOutcome.COLLECTED);
        assertThat(consumer.onMessage(sale("s-1", "m-100", "200000"))).isEqualTo(SaleOutcome.DUPLICATE);
        mvc.perform(get("/advances/{id}", id)).andExpect(jsonPath("$.collected").value(10000.00)).andExpect(jsonPath("$.remaining").value(102000.00));

        consumer.onMessage(sale("s-2", "m-100", "5000000"));
        mvc.perform(get("/advances/{id}", id)).andExpect(jsonPath("$.status").value("REPAID")).andExpect(jsonPath("$.collected").value(112000.00));
        mvc.perform(get("/advances/{id}/remittances", id)).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void one_active_advance_per_merchant_and_unknown_merchants_are_ignored() throws Exception {
        fund("m-200", "100000");
        var body = "{\"merchantId\":\"m-200\",\"currency\":\"NGN\",\"dailySales\":[%s]}".formatted(history("50000"));
        mvc.perform(post("/advances").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnprocessableEntity());
        assertThat(consumer.onMessage(sale("s-9", "m-unknown", "1000"))).isEqualTo(SaleOutcome.NO_ACTIVE_ADVANCE);
    }

    @Test
    void poison_messages_are_rejected_for_the_dead_letter_topic() {
        assertThatThrownBy(() -> consumer.onMessage("not json")).isInstanceOf(JsonProcessingException.class);
        assertThatThrownBy(() -> consumer.onMessage("{\"eventId\":\"x\"}")).isInstanceOf(SalesConsumer.InvalidSaleException.class);
    }

    @Test
    void offer_endpoint_quotes_without_funding() throws Exception {
        mvc.perform(post("/offers").contentType(MediaType.APPLICATION_JSON).content("{\"dailySales\":[%s]}".formatted(history("50000"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(1500000.00));
        mvc.perform(post("/offers").contentType(MediaType.APPLICATION_JSON).content("{\"dailySales\":[1000,2000]}"))
                .andExpect(status().isUnprocessableEntity());
    }
}
