package com.neuroforge.service;

public record JiraProvisioningEvent(
        long requestId,
        String employeeCode,
        String email
) {}