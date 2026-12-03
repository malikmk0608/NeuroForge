package com.neuroforge.notification;

import java.util.ArrayList;
import java.util.Arrays;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;

public class AccessEmailSmoke {
    public static void main(String[] args) {
        var captured = new ArrayList<SimpleMailMessage>();
        MailSender mock = new MailSender() {
            @Override
            public void send(SimpleMailMessage message) {
                captured.add(message);
            }

            @Override
            public void send(SimpleMailMessage... messages) {
                captured.addAll(Arrays.asList(messages));
            }
        };
        String privateLink = "https://sandbox.atlassian.net/invite/example-test-only";
        var sender = new AccessEmailSender(mock, "sender@example.test", privateLink);
        sender.send(new AccessEmailOutbox.Pending(1, "hr.operations", "one@example.test", "Employee One",
            "EF-1001", "ROLE_CHANGE", "ENGINEER", true));
        sender.send(new AccessEmailOutbox.Pending(2, "hr.operations", "two@example.test", "Employee Two",
            "EF-1002", "ROLE_CHANGE", "FINANCE", false));
        sender.send(new AccessEmailOutbox.Pending(3, "hr.operations", "one@example.test", "Employee One",
            "EF-1001", "OFFBOARD", null, false));
        check(captured.size() == 3);
        check(Arrays.equals(captured.get(0).getTo(), new String[]{"one@example.test"}));
        check(captured.get(0).getText().contains(privateLink));
        check(Arrays.equals(captured.get(1).getTo(), new String[]{"two@example.test"}));
        check(!captured.get(1).getText().contains(privateLink));
        check(!captured.get(2).getText().contains(privateLink));
        check(captured.get(2).getText().contains("offboarding"));
        for (String invalid : new String[]{"https://sandbox.atlassian.net/jira", "https://invalid.example/private-value"}) {
            try {
                new AccessEmailSender(mock, "sender@example.test", invalid);
                throw new AssertionError("Invalid invite URL accepted");
            } catch (IllegalStateException expected) {
                check(!expected.getMessage().contains(invalid));
            }
        }
        System.out.println("PASS mock email delivery, employee recipient, invite-only link and configuration validation.");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Employee access email regression");
    }
}
