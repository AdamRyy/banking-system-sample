package com.example.banking.service;

import com.example.banking.dto.TransferRequest;
import com.example.banking.dto.TransferResponse;
import com.example.banking.event.TransferCompletedEvent;
import com.example.banking.model.Account;
import com.example.banking.model.TransferDirection;
import com.example.banking.model.TransferHistory;
import com.example.banking.repository.TransferHistoryRepository;
import io.namastack.outbox.Outbox;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final AccountService accountService;
    private final TransferHistoryRepository transferHistoryRepository;
    private final Clock clock;
    private final Outbox outbox;

    /**
     * One transaction: both balances change or neither does. There is no save() call, because
     * the accounts are managed entities and JPA flushes their changes (with the @Version check) on commit.
     */
    @Transactional
    public TransferResponse transfer(TransferRequest request) {
        Account source = accountService.getAccount(request.sourceId()); // 404 if unknown
        Account target = accountService.getAccount(request.targetId()); // 404 if unknown
        source.debit(request.amount(), clock); // 422 if limit or funds are short
        target.credit(request.amount());

        Instant now = clock.instant();
        TransferHistory outgoing =
                source.recordTransfer(target.getAccountNumber(), request.amount(), now, TransferDirection.OUTGOING);
        transferHistoryRepository.saveAll(List.of(
                outgoing,
                target.recordTransfer(source.getAccountNumber(), request.amount(), now, TransferDirection.INCOMING)));

        // Stored in the outbox in this transaction, so it exists exactly when the transfer commits. The relay sends
        // it to Kafka later, keyed by the source account so one account's events keep their order.
        // There's no transfer entity, so the OUTGOING row's id (set by the IDENTITY insert) identifies the transfer.
        TransferCompletedEvent event = new TransferCompletedEvent(
                outgoing.getId(), source.getAccountNumber(), target.getAccountNumber(), outgoing.getAmount(), now);
        outbox.schedule(event, event.sourceAccountNumber());
        return TransferResponse.from(request, source);
    }
}
