package com.splitledger.notify.service;

import com.splitledger.events.ExpenseEvent;
import com.splitledger.events.SettlementEvent;
import com.splitledger.events.SplitSharePayload;
import com.splitledger.notify.dto.NotifyDtos.*;
import com.splitledger.notify.entity.AppNotification;
import com.splitledger.notify.entity.SupportTicket;
import com.splitledger.notify.repository.AppNotificationRepository;
import com.splitledger.notify.repository.SupportTicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationDispatchService {

    private final AppNotificationRepository notificationRepository;
    private final SupportTicketRepository supportRepository;
    private final JavaMailSender mailSender;
    private final RestClient restClient;

    @Value("${app.services.auth-url}")
    private String authServiceUrl;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    @Value("${app.support-email}")
    private String supportEmail;

    @Value("${spring.mail.username:}")
    private String mailFrom;

    @KafkaListener(
            topics = "${app.kafka.topics.settlement-events}",
            groupId = "${app.kafka.consumer-group}"
    )
    @Transactional
    public void onSettlementEvent(SettlementEvent event) {
        String settlementId = event.settlementId().toString();
        String payerId = event.payerId().toString();
        String payeeId = event.payeeId().toString();
        UserInfo payer = fetchUser(payerId);
        UserInfo payee = fetchUser(payeeId);

        switch (event.eventType()) {
            case "SETTLEMENT_CLAIM_SUBMITTED" -> {
                String title = "Verify Settlement: " + event.currency() + " " + event.amount();
                String msg = payer.fullName() + " marked " + event.currency() + " " + event.amount()
                        + " as paid. Please check your bank/UPI app and verify or reject.";
                saveInApp(payeeId, event.eventType(), title, msg, settlementId);

                String verifyLink = frontendUrl + "/settlements/" + settlementId + "/verify";
                sendEmail(
                        payee.email(),
                        "Action Required: Verify " + event.currency() + " " + event.amount() + " settlement from " + payer.fullName(),
                        "Hi " + payee.fullName() + ",\n\n"
                                + payer.fullName() + " has marked a payment of " + event.currency() + " " + event.amount() + " as paid.\n"
                                + "Please verify receipt in your bank/UPI app and confirm or reject in SplitLedger:\n"
                                + verifyLink + "\n\n— SplitLedger"
                );
            }
            case "SETTLEMENT_COMPLETED" -> {
                String title = "Settlement Verified";
                String msg = payee.fullName() + " verified your payment of " + event.currency() + " " + event.amount() + ".";
                saveInApp(payerId, event.eventType(), title, msg, settlementId);

                sendEmail(
                        payer.email(),
                        "Settlement Completed: " + event.currency() + " " + event.amount(),
                        "Hi " + payer.fullName() + ",\n\n"
                                + payee.fullName() + " has confirmed receipt of " + event.currency() + " " + event.amount() + ".\n\n— SplitLedger"
                );
            }
            case "SETTLEMENT_REJECTED" -> {
                String title = "Settlement Rejected — Action Needed";
                String msg = payee.fullName() + " rejected your " + event.currency() + " " + event.amount()
                        + " payment claim. Open the app to view remarks and retry.";
                saveInApp(payerId, event.eventType(), title, msg, settlementId);

                String retryLink = frontendUrl + "/settlements/" + settlementId;
                sendEmail(
                        payer.email(),
                        "Settlement Claim Rejected by " + payee.fullName(),
                        "Hi " + payer.fullName() + ",\n\n"
                                + payee.fullName() + " did not confirm receipt of " + event.currency() + " " + event.amount() + ".\n"
                                + "Your settlement remains open. View remarks and retry here:\n"
                                + retryLink + "\n\n— SplitLedger"
                );
            }
            default -> log.debug("Ignoring settlement event type: {}", event.eventType());
        }
    }

    @KafkaListener(
            topics = "${app.kafka.topics.expense-events}",
            groupId = "${app.kafka.consumer-group}"
    )
    @Transactional
    public void onExpenseEvent(ExpenseEvent event) {
        String paidById = event.paidByUserId().toString();
        UserInfo payer = fetchUser(paidById);

        for (SplitSharePayload split : event.splits()) {
            String memberId = split.userId().toString();
            if (!memberId.equals(paidById)) {
                saveInApp(
                        memberId,
                        event.eventType(),
                        "New Expense: " + event.title(),
                        payer.fullName() + " added '" + event.title() + "'. Your share is " + event.currency() + " " + split.owedAmount() + ".",
                        event.expenseId().toString()
                );
            }
        }
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getUserNotifications(String userId) {
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(n -> new NotificationResponse(
                        n.getId(), n.getEventType(), n.getTitle(), n.getMessage(),
                        n.getReferenceId(), n.isRead(), n.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public void markRead(String userId, String notificationId) {
        AppNotification n = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new IllegalArgumentException("Notification not found"));
        if (!n.getUserId().equals(userId)) {
            throw new IllegalArgumentException("Unauthorized notification access");
        }
        n.setRead(true);
        notificationRepository.save(n);
    }

    @Transactional
    public SupportTicket submitSupportTicket(String userId, SupportRequest req) {
        SupportTicket ticket = supportRepository.save(SupportTicket.builder()
                .userId(userId)
                .category(req.category().trim().toUpperCase())
                .subject(req.subject().trim())
                .description(req.description().trim())
                .build());

        UserInfo user = fetchUser(userId);
        sendEmail(
                supportEmail,
                "[SplitLedger " + ticket.getCategory() + "] " + ticket.getSubject(),
                "Ticket ID: " + ticket.getId() + "\n"
                        + "From: " + user.fullName() + " (" + user.email() + ", ID: " + userId + ")\n"
                        + "Category: " + ticket.getCategory() + "\n\n"
                        + ticket.getDescription()
        );
        return ticket;
    }

    private void saveInApp(String userId, String eventType, String title, String message, String refId) {
        notificationRepository.save(AppNotification.builder()
                .userId(userId)
                .eventType(eventType)
                .title(title)
                .message(message)
                .referenceId(refId)
                .read(false)
                .build());
    }

    private UserInfo fetchUser(String userId) {
        try {
            UserInfo info = restClient.get()
                    .uri(authServiceUrl + "/api/v1/users/{id}", userId)
                    .retrieve()
                    .body(UserInfo.class);
            if (info != null) return info;
        } catch (Exception ex) {
            log.warn("Could not fetch user {} from auth-user-service: {}", userId, ex.getMessage());
        }
        return new UserInfo(userId, "SplitLedger Member", null, null);
    }

    private void sendEmail(String to, String subject, String body) {
        if (to == null || to.isBlank() || mailFrom == null || mailFrom.isBlank()) {
            log.info("Skipping SMTP email (recipient or MAIL_USERNAME not configured). Subject: {}", subject);
            return;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(mailFrom);
            msg.setTo(to);
            msg.setSubject(subject);
            msg.setText(body);
            mailSender.send(msg);
        } catch (Exception ex) {
            log.error("Failed to send email to {}: {}", to, ex.getMessage());
        }
    }
}
