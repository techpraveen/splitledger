package com.splitledger.settlement.service;

import com.splitledger.events.ExpenseEvent;
import com.splitledger.events.SplitSharePayload;
import com.splitledger.settlement.entity.GroupLedgerEntry;
import com.splitledger.settlement.repository.GroupLedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ExpenseEventConsumer {

    private final GroupLedgerEntryRepository ledgerEntryRepository;

    @KafkaListener(
            topics = "${app.kafka.topics.expense-events}",
            groupId = "${app.kafka.consumer-group}"
    )
    @Transactional
    public void onExpenseCreated(ExpenseEvent event) {
        String sourceId = event.expenseId().toString();
        String groupId = event.groupId().toString();
        String payerId = event.paidByUserId().toString();

        Map<String, BigDecimal> netDeltas = new HashMap<>();
        netDeltas.merge(payerId, event.totalAmount(), BigDecimal::add);

        for (SplitSharePayload split : event.splits()) {
            String memberId = split.userId().toString();
            netDeltas.merge(memberId, split.owedAmount().negate(), BigDecimal::add);
        }

        for (Map.Entry<String, BigDecimal> entry : netDeltas.entrySet()) {
            String userId = entry.getKey();
            if (!ledgerEntryRepository.existsBySourceIdAndUserIdAndEntryType(sourceId, userId, "EXPENSE")) {
                ledgerEntryRepository.save(GroupLedgerEntry.builder()
                        .sourceId(sourceId)
                        .groupId(groupId)
                        .userId(userId)
                        .deltaAmount(entry.getValue())
                        .entryType("EXPENSE")
                        .build());
            }
        }
    }
}
