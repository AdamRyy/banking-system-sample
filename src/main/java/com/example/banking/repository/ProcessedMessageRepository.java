package com.example.banking.repository;

import com.example.banking.model.ProcessedMessage;
import com.example.banking.model.ProcessedMessageId;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, ProcessedMessageId> {

    /**
     * Records the message for the subscriber and returns 1, or returns 0 when it is already recorded (a duplicate).
     * ON CONFLICT instead of a failing insert, because a PK violation would abort the caller's transaction.
     * MANDATORY: it must join the consumer's transaction, so a failure after it removes the marker again.
     */
    @Modifying
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = """
            INSERT INTO processed_messages (subscriber_id, msg_id, processed_at)
            VALUES (:subscriberId, :msgId, :processedAt)
            ON CONFLICT (subscriber_id, msg_id) DO NOTHING""", nativeQuery = true)
    int insertIfAbsent(String subscriberId, long msgId, Instant processedAt);
}
