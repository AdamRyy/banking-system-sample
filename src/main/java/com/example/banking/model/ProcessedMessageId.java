package com.example.banking.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;

/** Primary key of {@link ProcessedMessage}: the consumer group and the message it handled. */
@Embeddable
public record ProcessedMessageId(
        @NotNull
        @Size(max = ProcessedMessage.SUBSCRIBER_ID_MAX_LENGTH)
        @Column(name = "subscriber_id", length = ProcessedMessage.SUBSCRIBER_ID_MAX_LENGTH, nullable = false)
        String subscriberId,

        @NotNull @Column(name = "msg_id", nullable = false) Long msgId)
        implements Serializable {}
