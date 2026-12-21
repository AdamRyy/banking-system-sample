package com.example.banking.service;

import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TransferIdGenerator {

    private static final String NEXT_ID_SQL = "SELECT nextval('transfer_id_seq')";

    private final JdbcTemplate jdbcTemplate;

    public long next() {
        return Objects.requireNonNull(jdbcTemplate.queryForObject(NEXT_ID_SQL, Long.class));
    }
}
