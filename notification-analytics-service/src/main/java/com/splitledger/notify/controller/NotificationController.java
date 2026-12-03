package com.splitledger.notify.controller;

import com.splitledger.events.SplitLedgerHeaders;
import com.splitledger.notify.dto.NotifyDtos.*;
import com.splitledger.notify.entity.SupportTicket;
import com.splitledger.notify.service.NotificationDispatchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationDispatchService dispatchService;

    @GetMapping("/notifications")
    public List<NotificationResponse> myNotifications(@RequestHeader(SplitLedgerHeaders.USER_ID) String userId) {
        return dispatchService.getUserNotifications(userId);
    }

    @PatchMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAsRead(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @PathVariable String id) {
        dispatchService.markRead(userId, id);
    }

    @PostMapping("/support")
    @ResponseStatus(HttpStatus.CREATED)
    public SupportTicket createSupportTicket(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody SupportRequest req) {
        return dispatchService.submitSupportTicket(userId, req);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }
}
