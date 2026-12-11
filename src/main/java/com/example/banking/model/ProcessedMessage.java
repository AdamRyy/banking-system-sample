package com.example.banking.model;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Marks a message as handled by one consumer group, so a redelivery is skipped. Written only through
 * {@link com.example.banking.repository.ProcessedMessageRepository#insertIfAbsent}.
 */
@Entity
@Table(name = "processed_messages")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) // for JPA only
public class ProcessedMessage {

    public static final int SUBSCRIBER_ID_MAX_LENGTH = 64;

    @Valid
    @EmbeddedId
    private ProcessedMessageId id;

    @NotNull
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
