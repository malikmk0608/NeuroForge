package com.neuroforge.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class NotificationListener {

    private final NotificationService notificationService;

    public NotificationListener(
            NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @TransactionalEventListener(
        phase = TransactionPhase.AFTER_COMMIT
    )
    public void handleNotification(NotificationEvent event) {

        notificationService.sendEmail(
            event.recipient(),
            event.subject(),
            event.body()
        );
    }
}