package com.example.banking.model;

import com.example.banking.exception.InsufficientFundsException;
import com.example.banking.exception.TransferLimitExceededException;
import com.example.banking.util.MoneyUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Read access is public. State changes only through {@link #debit(BigDecimal, Clock)}, which keeps
 * the balance and the used limit consistent, and {@link #credit(BigDecimal)}.
 */
@Entity
@Table(name = "accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) // for JPA only
public class Account {

    public static final int ACCOUNT_NUMBER_LENGTH = 26;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Size(min = ACCOUNT_NUMBER_LENGTH, max = ACCOUNT_NUMBER_LENGTH)
    @Column(name = "account_number", length = ACCOUNT_NUMBER_LENGTH, nullable = false, unique = true)
    private String accountNumber;

    @NotNull
    @Column(precision = 17, scale = MoneyUtils.SCALE, nullable = false)
    private BigDecimal balance;

    @Valid
    @Embedded
    private Limits limits;

    /** Optimistic lock: a concurrent change fails the commit instead of being overwritten (ADR 0004). */
    @Version
    private Long version;

    public Account(Long id, String accountNumber, BigDecimal balance, Limits limits) {
        this.id = id;
        this.accountNumber = accountNumber;
        this.balance = MoneyUtils.normalize(balance);
        this.limits = limits;
    }

    public void debit(BigDecimal amount, Clock clock) {
        limits.resetIfExpired(clock);
        if (!limits.allow(amount)) {
            throw new TransferLimitExceededException(id, amount, limits.getRemaining());
        }
        if (amount.compareTo(balance) > 0) {
            throw new InsufficientFundsException(id, amount, balance);
        }
        balance = balance.subtract(amount);
        limits.use(amount);
    }

    /** The only way to create a TransferHistory for this account. */
    public TransferHistory recordTransfer(
            String counterpartyAccountNumber, BigDecimal amount, Instant timestamp, TransferDirection direction) {
        return new TransferHistory(this, counterpartyAccountNumber, amount, timestamp, direction);
    }

    /** Incoming money: no limit applies, limits only cap outgoing transfers. */
    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }
}
