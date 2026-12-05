package com.splitledger.settlement.service;

import com.splitledger.events.SettlementEvent;
import com.splitledger.settlement.dto.SettlementDtos.*;
import com.splitledger.settlement.entity.GroupLedgerEntry;
import com.splitledger.settlement.entity.Settlement;
import com.splitledger.settlement.entity.SettlementStatus;
import com.splitledger.settlement.repository.GroupLedgerEntryRepository;
import com.splitledger.settlement.repository.SettlementRepository;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class SettlementService {

    private final SettlementRepository settlementRepository;
    private final GroupLedgerEntryRepository ledgerEntryRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final RedissonClient redissonClient;

    @Value("${app.kafka.topics.settlement-events}")
    private String settlementEventsTopic;

    @Transactional
    public SettlementResponse initiateSettlement(String payerId, String idempotencyKey, InitiateSettlementRequest req) {
        if (payerId.equals(req.payeeId())) {
            throw new IllegalArgumentException("Payer and payee cannot be the same user");
        }
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<Settlement> existing = settlementRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                return toResponse(existing.get());
            }
        }

        Settlement settlement = Settlement.builder()
                .groupId(req.groupId())
                .payerId(payerId)
                .payeeId(req.payeeId())
                .payeeUpiId(req.payeeUpiId() != null ? req.payeeUpiId().trim() : null)
                .payeeName(req.payeeName() != null ? req.payeeName().trim() : "Receiver")
                .amount(req.amount())
                .currency(req.currency() != null && !req.currency().isBlank() ? req.currency().trim() : "INR")
                .status(SettlementStatus.PENDING)
                .idempotencyKey(idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey : null)
                .build();

        Settlement saved = settlementRepository.save(settlement);
        publishSettlementEvent("SETTLEMENT_INITIATED", saved);
        return toResponse(saved);
    }

    @Transactional
    public SettlementResponse claimPayment(String payerId, String settlementId, ClaimPaymentRequest req) {
        RLock lock = redissonClient.getLock("lock:settlement:" + settlementId);
        try {
            if (!lock.tryLock(5, 10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Settlement is currently being processed, retry shortly");
            }
            Settlement s = settlementRepository.findById(settlementId)
                    .orElseThrow(() -> new IllegalArgumentException("Settlement not found"));

            if (!s.getPayerId().equals(payerId)) {
                throw new IllegalArgumentException("Only the payer can mark this settlement as paid");
            }
            if (s.getStatus() != SettlementStatus.PENDING && s.getStatus() != SettlementStatus.REJECTED) {
                throw new IllegalArgumentException("Cannot claim payment in status: " + s.getStatus());
            }

            s.setStatus(SettlementStatus.CONFIRMATION_PENDING);
            s.setUtrReference(req != null && req.utrReference() != null ? req.utrReference().trim() : null);
            s.setRejectionRemarks(null);

            Settlement saved = settlementRepository.save(s);
            publishSettlementEvent("SETTLEMENT_CLAIM_SUBMITTED", saved);
            return toResponse(saved);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while acquiring settlement lock");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Transactional
    public SettlementResponse verifySettlement(String payeeId, String settlementId, VerifySettlementRequest req) {
        RLock lock = redissonClient.getLock("lock:settlement:" + settlementId);
        try {
            if (!lock.tryLock(5, 10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Settlement is currently being processed, retry shortly");
            }
            Settlement s = settlementRepository.findById(settlementId)
                    .orElseThrow(() -> new IllegalArgumentException("Settlement not found"));

            if (!s.getPayeeId().equals(payeeId)) {
                throw new IllegalArgumentException("Only the receiver (payee) can verify this settlement");
            }
            if (s.getStatus() != SettlementStatus.CONFIRMATION_PENDING) {
                throw new IllegalArgumentException("Settlement is not awaiting confirmation (current: " + s.getStatus() + ")");
            }

            if (req.approved()) {
                s.setStatus(SettlementStatus.COMPLETED);
                s.setRejectionRemarks(null);
                Settlement saved = settlementRepository.save(s);
                recordCompletedSettlementInLedger(saved);
                publishSettlementEvent("SETTLEMENT_COMPLETED", saved);
                return toResponse(saved);
            } else {
                if (req.rejectionRemarks() == null || req.rejectionRemarks().isBlank()) {
                    throw new IllegalArgumentException("Rejection remarks are required when rejecting a settlement");
                }
                s.setStatus(SettlementStatus.REJECTED);
                s.setRejectionRemarks(req.rejectionRemarks().trim());
                Settlement saved = settlementRepository.save(s);
                publishSettlementEvent("SETTLEMENT_REJECTED", saved);
                return toResponse(saved);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while acquiring settlement lock");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Transactional(readOnly = true)
    public List<SettlementResponse> getGroupSettlements(String groupId) {
        return settlementRepository.findByGroupIdOrderByCreatedAtDesc(groupId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SettlementResponse> getPendingVerificationsForPayee(String payeeId) {
        return settlementRepository.findByPayeeIdAndStatusOrderByUpdatedAtDesc(payeeId, SettlementStatus.CONFIRMATION_PENDING)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NetMemberBalance> getGroupNetBalances(String groupId) {
        List<GroupLedgerEntry> entries = ledgerEntryRepository.findByGroupId(groupId);
        Map<String, BigDecimal> netMap = new HashMap<>();
        for (GroupLedgerEntry entry : entries) {
            netMap.merge(entry.getUserId(), entry.getDeltaAmount(), BigDecimal::add);
        }
        return netMap.entrySet().stream()
                .map(e -> new NetMemberBalance(e.getKey(), e.getValue()))
                .toList();
    }

    @Transactional(readOnly = true)
    @SuppressWarnings({"unchecked", "rawtypes"})
    public List getSimplifiedGroupDebts(String groupId) {
        List entries = ledgerEntryRepository.findByGroupId(groupId);
        Map netMap = new HashMap();
        for (Object obj : entries) {
            GroupLedgerEntry entry = (GroupLedgerEntry) obj;
            netMap.merge(entry.getUserId(), entry.getDeltaAmount(), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
        }

        List credIds = new ArrayList();
        List credAmts = new ArrayList();
        List debtIds = new ArrayList();
        List debtAmts = new ArrayList();
        BigDecimal epsilon = new BigDecimal("0.01");

        for (Object obj : netMap.entrySet()) {
            Map.Entry e = (Map.Entry) obj;
            BigDecimal val = ((BigDecimal) e.getValue()).setScale(2, java.math.RoundingMode.HALF_UP);
            if (val.compareTo(epsilon) >= 0) {
                credIds.add(e.getKey());
                credAmts.add(val);
            } else if (val.negate().compareTo(epsilon) >= 0) {
                debtIds.add(e.getKey());
                debtAmts.add(val.negate());
            }
        }

        List transfers = new ArrayList();
        while (true) {
            int maxCred = -1;
            for (int i = 0; i < credAmts.size(); i++) {
                BigDecimal cur = (BigDecimal) credAmts.get(i);
                if (cur.compareTo(epsilon) >= 0 && (maxCred == -1 || cur.compareTo((BigDecimal) credAmts.get(maxCred)) > 0)) {
                    maxCred = i;
                }
            }
            int maxDebt = -1;
            for (int i = 0; i < debtAmts.size(); i++) {
                BigDecimal cur = (BigDecimal) debtAmts.get(i);
                if (cur.compareTo(epsilon) >= 0 && (maxDebt == -1 || cur.compareTo((BigDecimal) debtAmts.get(maxDebt)) > 0)) {
                    maxDebt = i;
                }
            }
            if (maxCred == -1 || maxDebt == -1) break;

            BigDecimal cVal = (BigDecimal) credAmts.get(maxCred);
            BigDecimal dVal = (BigDecimal) debtAmts.get(maxDebt);
            BigDecimal settled = cVal.min(dVal);
            transfers.add(new SimplifiedDebtItem((String) debtIds.get(maxDebt), (String) credIds.get(maxCred), settled));
            credAmts.set(maxCred, cVal.subtract(settled));
            debtAmts.set(maxDebt, dVal.subtract(settled));
        }
        return transfers;
    }

    private void recordCompletedSettlementInLedger(Settlement s) {
        if (!ledgerEntryRepository.existsBySourceIdAndUserIdAndEntryType(s.getId(), s.getPayerId(), "SETTLEMENT")) {
            ledgerEntryRepository.save(GroupLedgerEntry.builder()
                    .sourceId(s.getId())
                    .groupId(s.getGroupId())
                    .userId(s.getPayerId())
                    .deltaAmount(s.getAmount())
                    .entryType("SETTLEMENT")
                    .build());
        }
        if (!ledgerEntryRepository.existsBySourceIdAndUserIdAndEntryType(s.getId(), s.getPayeeId(), "SETTLEMENT")) {
            ledgerEntryRepository.save(GroupLedgerEntry.builder()
                    .sourceId(s.getId())
                    .groupId(s.getGroupId())
                    .userId(s.getPayeeId())
                    .deltaAmount(s.getAmount().negate())
                    .entryType("SETTLEMENT")
                    .build());
        }
    }

    private void publishSettlementEvent(String eventType, Settlement s) {
        SettlementEvent event = new SettlementEvent(
                UUID.randomUUID(),
                eventType,
                Instant.now(),
                UUID.fromString(s.getId()),
                UUID.fromString(s.getGroupId()),
                UUID.fromString(s.getPayerId()),
                UUID.fromString(s.getPayeeId()),
                s.getAmount(),
                s.getCurrency()
        );
        kafkaTemplate.send(settlementEventsTopic, s.getGroupId(), event);
    }

    private String buildUpiDeepLink(Settlement s) {
        if (s.getPayeeUpiId() == null || s.getPayeeUpiId().isBlank()) {
            return null;
        }
        String pa = URLEncoder.encode(s.getPayeeUpiId(), StandardCharsets.UTF_8);
        String pn = URLEncoder.encode(s.getPayeeName() != null ? s.getPayeeName() : "SplitLedgerUser", StandardCharsets.UTF_8);
        String tn = URLEncoder.encode("SplitLedger-" + s.getId().substring(0, 8), StandardCharsets.UTF_8);
        return "upi://pay?pa=" + pa + "&pn=" + pn + "&am=" + s.getAmount().toPlainString() + "&cu=" + s.getCurrency() + "&tn=" + tn;
    }

    private SettlementResponse toResponse(Settlement s) {
        return new SettlementResponse(
                s.getId(), s.getGroupId(), s.getPayerId(), s.getPayeeId(),
                s.getPayeeUpiId(), s.getPayeeName(), s.getAmount(), s.getCurrency(),
                s.getStatus(), buildUpiDeepLink(s), s.getUtrReference(),
                s.getRejectionRemarks(), s.getCreatedAt(), s.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, Object> checkUserDeletionEligibility(String userId) {
        java.util.Map<String, BigDecimal> perGroup = new java.util.HashMap<>();
        for (GroupLedgerEntry entry : ledgerEntryRepository.findByUserId(userId)) {
            perGroup.merge(entry.getGroupId(), entry.getDeltaAmount(), BigDecimal::add);
        }

        BigDecimal totalOwed = BigDecimal.ZERO;
        BigDecimal totalToReceive = BigDecimal.ZERO;
        for (BigDecimal net : perGroup.values()) {
            BigDecimal normalized = net.setScale(2, java.math.RoundingMode.HALF_UP);
            if (normalized.compareTo(BigDecimal.ZERO) < 0) {
                totalOwed = totalOwed.add(normalized.abs());
            } else if (normalized.compareTo(BigDecimal.ZERO) > 0) {
                totalToReceive = totalToReceive.add(normalized);
            }
        }

        long pendingAsPayer = settlementRepository.findByPayerIdOrderByUpdatedAtDesc(userId).stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING || s.getStatus() == SettlementStatus.CONFIRMATION_PENDING)
                .count();
        long pendingAsPayee = settlementRepository.findByPayeeIdOrderByUpdatedAtDesc(userId).stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING || s.getStatus() == SettlementStatus.CONFIRMATION_PENDING)
                .count();
        long openSettlements = pendingAsPayer + pendingAsPayee;

        boolean eligible = totalOwed.compareTo(BigDecimal.ZERO) == 0
                && totalToReceive.compareTo(BigDecimal.ZERO) == 0
                && openSettlements == 0;

        String reason = null;
        if (!eligible) {
            java.util.List<String> blockers = new java.util.ArrayList<>();
            if (totalOwed.compareTo(BigDecimal.ZERO) > 0) {
                blockers.add("you still owe INR " + totalOwed.toPlainString());
            }
            if (totalToReceive.compareTo(BigDecimal.ZERO) > 0) {
                blockers.add("you have INR " + totalToReceive.toPlainString() + " pending to receive");
            }
            if (openSettlements > 0) {
                blockers.add(openSettlements + " pending/unverified UPI settlement(s)");
            }
            reason = "Cannot delete account yet because " + String.join(", ", blockers) + ". Please settle all balances first.";
        }

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("eligible", eligible);
        result.put("totalOwed", totalOwed);
        result.put("totalToReceive", totalToReceive);
        result.put("openSettlements", openSettlements);
        result.put("reason", reason);
        return result;
    }

}
