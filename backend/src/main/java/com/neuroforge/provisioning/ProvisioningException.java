package com.neuroforge.provisioning;

/** Carries a message safe to show in the request history. */
public class ProvisioningException extends RuntimeException {
    public ProvisioningException(String message) {
        super(message);
    }
}
