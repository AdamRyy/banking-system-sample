package com.example.banking.dto;

import com.example.banking.util.MoneyUtils;
import java.math.BigDecimal;

public record TransferResponse(
        Long sourceId, Long targetId, BigDecimal amount, BigDecimal accBalance, BigDecimal remainingLimit) {

    public static TransferResponse from(TransferRequest request, BigDecimal accBalance, BigDecimal remainingLimit) {
        return new TransferResponse(
                request.sourceId(),
                request.targetId(),
                MoneyUtils.normalize(request.amount()),
                accBalance,
                remainingLimit);
    }
}
