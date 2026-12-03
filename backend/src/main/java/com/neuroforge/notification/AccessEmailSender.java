package com.neuroforge.notification;

import java.net.URI;
import java.util.Locale;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;

final class AccessEmailSender {
    private final MailSender mail;
    private final String from;
    private final String invitation;

    AccessEmailSender(MailSender mail, String from, String invitation) {
        this.mail = mail;
        this.from = from;
        this.invitation = checkedUrl(invitation);
    }

    void send(AccessEmailOutbox.Pending pending) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(pending.recipient());
        boolean invite = pending.includeInvite();
        message.setSubject(invite ? "Your Jira access request has been approved"
            : "Your NeuroForge access change was applied");
        String change = pending.action().equals("OFFBOARD")
            ? "Your offboarding access change was applied."
            : "Your role change to " + pending.role() + " was applied.";
        String jira = invite ? "\n\nAccept your Jira invitation using this link:\n" + invitation : "";
        message.setText("Hello " + pending.name() + ",\n\n" + change + jira
            + "\n\nNeuroForge Access Management\nRequest #" + pending.requestId());
        mail.send(message);
    }

    private static String checkedUrl(String value) {
        try {
            var uri = URI.create(value.strip());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath();
            boolean atlassian = host.endsWith(".atlassian.net") || host.endsWith(".atlassian.com");
            if ("https".equals(uri.getScheme()) && atlassian && uri.getRawUserInfo() == null
                && uri.getPort() == -1 && path != null && !path.isBlank()
                && !path.equals("/") && !path.equals("/jira") && !path.equals("/jira/")) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException invalid) {
            // Report the setting name without echoing any part of the URL.
        }
        throw new IllegalStateException("Enter the Atlassian-generated Jira invitation URL in the private settings.");
    }
}
