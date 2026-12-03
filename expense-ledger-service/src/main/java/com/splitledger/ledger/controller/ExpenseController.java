package com.splitledger.ledger.controller;

import com.splitledger.events.SplitLedgerHeaders;
import com.splitledger.ledger.dto.LedgerDtos.*;
import com.splitledger.ledger.service.ExpenseLedgerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/expenses")
@RequiredArgsConstructor
public class ExpenseController {

    private final ExpenseLedgerService ledgerService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ExpenseResponse create(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody CreateExpenseRequest req) {
        return ledgerService.createExpense(userId, req);
    }

    @GetMapping("/group/{groupId}")
    public List<ExpenseResponse> listByGroup(@PathVariable String groupId) {
        return ledgerService.getGroupExpenses(groupId);
    }

    @GetMapping("/group/{groupId}/balances")
    public List<UserBalanceResponse> groupBalances(@PathVariable String groupId) {
        return ledgerService.getGroupExpenseBalances(groupId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }
}
