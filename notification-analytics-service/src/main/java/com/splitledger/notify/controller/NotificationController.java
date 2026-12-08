package com.splitledger.notify.controller;

import com.splitledger.events.SplitLedgerHeaders;
import com.splitledger.notify.dto.NotifyDtos.*;
import com.splitledger.notify.entity.SupportTicket;
import com.splitledger.notify.service.NotificationDispatchService;
import com.splitledger.notify.service.SseRegistryService;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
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
    private final SseRegistryService sseRegistryService;

    @GetMapping("/notifications")
    public List<NotificationResponse> myNotifications(@RequestHeader(SplitLedgerHeaders.USER_ID) String userId) {
        return dispatchService.getUserNotifications(userId);
    }

    @GetMapping(value = "/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamNotifications(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return sseRegistryService.subscribe(userId);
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
