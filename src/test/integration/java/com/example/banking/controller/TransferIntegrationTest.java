package com.example.banking.controller;

import static com.example.banking.controller.TestHeaders.withValidHeaders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.banking.BankingSpringBootTest;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Only what needs the full context (ADR 0014). Transfer results are in TransferServiceIntegrationTest and
 * TransferE2ETest, rules in the unit tests. MockMvc runs on the test thread, so @Transactional also rolls back
 * the request's changes. Hibernate statistics are on only here, for the N+1 check.
 */
@BankingSpringBootTest
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Transactional
class TransferIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldReturnForbiddenWhenLimitsRequestedWithTokenForAnotherAccount() throws Exception {
        // when & then
        // One wiring case through the real security filter chain; the rule itself is in RequestHeadersInterceptorTest.
        mockMvc.perform(withValidHeaders(get("/api/v1/accounts/2/limits"), 1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /** Guards against N+1: the lazy account must never be loaded while mapping rows to DTOs. */
    @Test
    void shouldRunFixedNumberOfQueriesWhenAnyTransfersPageIsRequested() throws Exception {
        // given
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(withValidHeaders(post("/api/v1/transfers"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sourceId\":1,\"targetId\":2,\"amount\":10}"))
                    .andExpect(status().isCreated());
        }
        entityManager.flush();
        entityManager.clear();
        Statistics stats = entityManager
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        stats.clear();

        // when & then
        mockMvc.perform(withValidHeaders(get("/api/v1/accounts/1/transfers?size=2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));

        assertThat(stats.getPrepareStatementCount()).isEqualTo(3); // existsById + page select + count
        assertThat(stats.getEntityLoadCount()).isEqualTo(2); // the 2 history rows; no Account was loaded
    }
}
