package com.example.banking.service;

import static com.example.banking.util.MoneyUtils.normalize;

import com.example.banking.dto.TransferRequest;
import com.example.banking.dto.TransferResponse;
import com.example.banking.event.TransferCompletedEvent;
import io.namastack.outbox.Outbox;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final AccountService accountService;
    private final TransferHistoryService transferHistoryService;
    private final TransferIdGenerator transferIdGenerator;
    private final Clock clock;
    private final Outbox outbox;

    @Transactional
    public TransferResponse transfer(TransferRequest request) {
        var now = clock.instant();
        var sourceAccountId = request.sourceId();
        var targetAccountId = request.targetId();
        var amount = request.amount();

        var sourceAccount = accountService.getAccount(sourceAccountId);
        var targetAccount = accountService.getAccount(targetAccountId);

        sourceAccount.debit(amount, clock);
        targetAccount.credit(amount);
        accountService.save(sourceAccount);
        accountService.save(targetAccount);

        var transferId = transferIdGenerator.next();
        var sourceAccountNumber = sourceAccount.getAccountNumber();
        var targetAccountNumber = targetAccount.getAccountNumber();
        transferHistoryService.save(transferId, sourceAccount, targetAccount, amount, now);

        var transferCompletedEvent = new TransferCompletedEvent(
                transferId, sourceAccountNumber, targetAccountNumber, normalize(amount), now);
        outbox.schedule(transferCompletedEvent, transferCompletedEvent.sourceAccountNumber());
        return TransferResponse.from(
                request, sourceAccount.getBalance(), sourceAccount.getLimits().getRemaining());
    }
}
