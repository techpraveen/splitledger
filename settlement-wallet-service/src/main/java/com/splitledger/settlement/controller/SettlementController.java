package com.splitledger.settlement.controller;

import com.splitledger.events.SplitLedgerHeaders;
import com.splitledger.settlement.dto.SettlementDtos.*;
import com.splitledger.settlement.service.SettlementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/settlements")
@RequiredArgsConstructor
public class SettlementController {

    private final SettlementService settlementService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SettlementResponse initiate(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @RequestHeader(value = SplitLedgerHeaders.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody InitiateSettlementRequest req) {
        return settlementService.initiateSettlement(userId, idempotencyKey, req);
    }

    @PostMapping("/{settlementId}/claim-payment")
    public SettlementResponse claimPayment(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @PathVariable String settlementId,
            @RequestBody(required = false) ClaimPaymentRequest req) {
        return settlementService.claimPayment(userId, settlementId, req);
    }

    @PostMapping("/{settlementId}/verify")
    public SettlementResponse verifySettlement(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @PathVariable String settlementId,
            @Valid @RequestBody VerifySettlementRequest req) {
        return settlementService.verifySettlement(userId, settlementId, req);
    }

    @GetMapping("/group/{groupId}")
    public List<SettlementResponse> groupSettlements(@PathVariable String groupId) {
        return settlementService.getGroupSettlements(groupId);
    }

    @GetMapping("/group/{groupId}/balances")
    public List<NetMemberBalance> netGroupBalances(@PathVariable String groupId) {
        return settlementService.getGroupNetBalances(groupId);
    }

    @GetMapping("/group/{groupId}/simplified")
    public List<SimplifiedDebtItem> simplifiedDebts(@PathVariable String groupId) {
        return settlementService.getSimplifiedGroupDebts(groupId);
    }

    @GetMapping("/pending-verifications")
    public List<SettlementResponse> pendingVerifications(@RequestHeader(SplitLedgerHeaders.USER_ID) String userId) {
        return settlementService.getPendingVerificationsForPayee(userId);
    }

    
    @GetMapping("/users/{userId}/deletion-eligibility")
    public Map<String, Object> deletionEligibility(@PathVariable String userId) {
        return settlementService.checkUserDeletionEligibility(userId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }
}
