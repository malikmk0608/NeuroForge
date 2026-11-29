package com.neuroforge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class NotificationService {

    private static final Logger log =
        LoggerFactory.getLogger(NotificationService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String sender;

    public NotificationService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public boolean sendEmail(String recipient,
                             String subject,
                             String body) {

        if (recipient == null || recipient.isBlank()) {
            log.warn("Notification skipped: no recipient");
            return false;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();

            message.setFrom(sender);
            message.setTo(recipient);
            message.setSubject(subject);
            message.setText(body);

            mailSender.send(message);

            log.info("Email notification sent");
            return true;

        } catch (Exception e) {
            log.error("Email delivery failed: {}",
                      e.getClass().getSimpleName());
            return false;
        }
    }
}