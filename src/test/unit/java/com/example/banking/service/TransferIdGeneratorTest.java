package com.example.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class TransferIdGeneratorTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private TransferIdGenerator transferIdGenerator;

    @Test
    void shouldReturnNextSequenceValueWhenCalled() {
        // given
        when(jdbcTemplate.queryForObject("SELECT nextval('transfer_id_seq')", Long.class))
                .thenReturn(41L);

        // when & then
        assertThat(transferIdGenerator.next()).isEqualTo(41L);
    }
}
