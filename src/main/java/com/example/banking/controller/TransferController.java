package com.example.banking.controller;

import com.example.banking.config.RequestHeadersInterceptor;
import com.example.banking.dto.TransferRequest;
import com.example.banking.dto.TransferResponse;
import com.example.banking.exception.ForbiddenException;
import com.example.banking.service.TransferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("api/v1/transfers")
@RequiredArgsConstructor
public class TransferController {

    private final TransferService transferService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransferResponse create(
            @Valid @RequestBody TransferRequest request,
            @RequestAttribute(RequestHeadersInterceptor.AUTHENTICATED_ACCOUNT_ID) Long authenticatedAccountId) {
        if (!authenticatedAccountId.equals(request.sourceId())) {
            throw new ForbiddenException(authenticatedAccountId, request.sourceId());
        }
        return transferService.transfer(request);
    }
}
