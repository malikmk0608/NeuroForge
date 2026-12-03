package com.neuroforge.service;

public record NotificationEvent(
    long requestId,
    String recipient,
    String subject,
    String body
) {}