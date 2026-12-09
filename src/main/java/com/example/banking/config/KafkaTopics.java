package com.example.banking.config;

/** Names only. The topics themselves are created by kafka-init in docker-compose.yml. */
public final class KafkaTopics {

    public static final String BANK_TRANSFERS_TOPIC = "bank-transfers";

    private KafkaTopics() {}
}
