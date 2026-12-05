package com.splitledger.ledger.service;

import com.splitledger.events.ExpenseEvent;
import com.splitledger.events.SplitSharePayload;
import com.splitledger.ledger.dto.LedgerDtos.*;
import com.splitledger.ledger.entity.Expense;
import com.splitledger.ledger.entity.ExpenseSplit;
import com.splitledger.ledger.repository.ExpenseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ExpenseLedgerService {

    private final ExpenseRepository expenseRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${app.kafka.topics.expense-events}")
    private String expenseEventsTopic;

    @Transactional
    public ExpenseResponse createExpense(String paidByUserId, CreateExpenseRequest req) {
        List<SplitItemRequest> resolvedSplits = resolveSplits(req);

        BigDecimal splitSum = resolvedSplits.stream()
                .map(SplitItemRequest::owedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (splitSum.compareTo(req.totalAmount()) != 0) {
            throw new IllegalArgumentException(
                    "Split amounts sum (" + splitSum + ") must equal totalAmount (" + req.totalAmount() + ")"
            );
        }

        String effectivePayerId = (req.paidByUserId() != null && !req.paidByUserId().isBlank())
                ? req.paidByUserId().trim()
                : paidByUserId;
        Expense expense = Expense.builder()
                .groupId(req.groupId())
                .paidByUserId(effectivePayerId)
                .title(req.title().trim())
                .category(req.category() != null && !req.category().isBlank() ? req.category().trim() : "GENERAL")
                .totalAmount(req.totalAmount())
                .currency(req.currency() != null && !req.currency().isBlank() ? req.currency().trim() : "INR")
                .build();

        for (SplitItemRequest item : resolvedSplits) {
            expense.getSplits().add(ExpenseSplit.builder()
                    .expense(expense)
                    .userId(item.userId())
                    .owedAmount(item.owedAmount())
                    .build());
        }

        Expense saved = expenseRepository.save(expense);
        publishExpenseCreatedEvent(saved);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ExpenseResponse> getGroupExpenses(String groupId) {
        return expenseRepository.findByGroupIdOrderByCreatedAtDesc(groupId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UserBalanceResponse> getGroupExpenseBalances(String groupId) {
        List<Expense> expenses = expenseRepository.findByGroupIdOrderByCreatedAtDesc(groupId);
        Map<String, BigDecimal> paidMap = new HashMap<>();
        Map<String, BigDecimal> owedMap = new HashMap<>();

        for (Expense e : expenses) {
            paidMap.merge(e.getPaidByUserId(), e.getTotalAmount(), BigDecimal::add);
            for (ExpenseSplit s : e.getSplits()) {
                owedMap.merge(s.getUserId(), s.getOwedAmount(), BigDecimal::add);
            }
        }

        Set<String> allUsers = new HashSet<>();
        allUsers.addAll(paidMap.keySet());
        allUsers.addAll(owedMap.keySet());

        return allUsers.stream()
                .map(uid -> {
                    BigDecimal paid = paidMap.getOrDefault(uid, BigDecimal.ZERO);
                    BigDecimal owed = owedMap.getOrDefault(uid, BigDecimal.ZERO);
                    return new UserBalanceResponse(uid, paid, owed, paid.subtract(owed));
                })
                .toList();
    }

    private List<SplitItemRequest> resolveSplits(CreateExpenseRequest req) {
        if (req.customSplits() != null && !req.customSplits().isEmpty()) {
            return req.customSplits();
        }
        if (req.equalSplitUserIds() == null || req.equalSplitUserIds().isEmpty()) {
            throw new IllegalArgumentException("Provide either equalSplitUserIds or customSplits");
        }
        int count = req.equalSplitUserIds().size();
        BigDecimal baseShare = req.totalAmount().divide(BigDecimal.valueOf(count), 2, RoundingMode.DOWN);
        BigDecimal remainder = req.totalAmount().subtract(baseShare.multiply(BigDecimal.valueOf(count)));

        List<SplitItemRequest> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BigDecimal share = (i == 0) ? baseShare.add(remainder) : baseShare;
            items.add(new SplitItemRequest(req.equalSplitUserIds().get(i), share));
        }
        return items;
    }

    private void publishExpenseCreatedEvent(Expense expense) {
        List<SplitSharePayload> splitPayloads = expense.getSplits().stream()
                .map(s -> new SplitSharePayload(UUID.fromString(s.getUserId()), s.getOwedAmount()))
                .toList();

        ExpenseEvent event = new ExpenseEvent(
                UUID.randomUUID(),
                "EXPENSE_CREATED",
                Instant.now(),
                UUID.fromString(expense.getGroupId()),
                UUID.fromString(expense.getId()),
                UUID.fromString(expense.getPaidByUserId()),
                expense.getTitle(),
                expense.getCategory(),
                expense.getTotalAmount(),
                expense.getCurrency(),
                splitPayloads
        );
        kafkaTemplate.send(expenseEventsTopic, expense.getGroupId(), event);
    }

    private ExpenseResponse toResponse(Expense e) {
        List<SplitItemResponse> splitDtos = e.getSplits().stream()
                .map(s -> new SplitItemResponse(s.getUserId(), s.getOwedAmount()))
                .toList();
        return new ExpenseResponse(
                e.getId(), e.getGroupId(), e.getPaidByUserId(),
                e.getTitle(), e.getCategory(), e.getTotalAmount(),
                e.getCurrency(), e.getCreatedAt(), splitDtos
        );
    }
}
