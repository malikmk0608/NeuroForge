package com.neuroforge.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "neuroforge.mail.enabled", havingValue = "true")
public class AccessEmailWorker {
    private final AccessEmailOutbox outbox;
    private final AccessEmailSender sender;

    public AccessEmailWorker(AccessEmailOutbox outbox, JavaMailSender mail,
                             @Value("${spring.mail.username:}") String username,
                             @Value("${spring.mail.password:}") String password,
                             @Value("${neuroforge.invite.url:}") String invitation) {
        this.outbox = outbox;
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                "The Gmail sender credentials are missing. Start NeuroForge with its existing GMAIL_APP_PASSWORD setting.");
        }
        this.sender = new AccessEmailSender(mail, username, invitation);
    }

    @Scheduled(fixedDelayString = "${neuroforge.mail.poll-ms:5000}")
    public void deliver() {
        for (var message : outbox.pending()) {
            if (!outbox.claim(message.requestId())) continue;
            if (!outbox.isCurrentRecipient(message)) {
                outbox.finish(message, "EMAIL_REQUIRED", "The employee email is missing or changed. Check it before retrying.");
                continue;
            }
            if (message.includeInvite() && !outbox.hasJiraAccess(message.employee())) {
                outbox.finish(message, "SKIPPED", "Jira access changed before the invitation could be sent.");
                continue;
            }
            try {
                sender.send(message);
            } catch (MailAuthenticationException rejected) {
                outbox.finish(message, "FAILED", "Gmail rejected the sender credentials. Update them and retry.");
                continue;
            } catch (MailException uncertain) {
                outbox.finish(message, "DELIVERY_UNKNOWN", "Gmail delivery could not be confirmed. Check the sender before resending.");
                continue;
            }
            outbox.finish(message, "SENT", null);
        }
    }
}
