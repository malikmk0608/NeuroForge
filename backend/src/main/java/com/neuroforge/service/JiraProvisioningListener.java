
package com.neuroforge.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.web.client.RestClientResponseException;

@Component
public class JiraProvisioningListener {

    private final JiraProvisioningService jira;

    public JiraProvisioningListener(
            JiraProvisioningService jira) {
        this.jira = jira;
    }

    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT)
    public void handle(JiraProvisioningEvent event) {

        System.out.println(
                "Jira event received for request #"
                + event.requestId());

        try {
            jira.inviteUser(event.email());

            System.out.println(
                    "Jira provisioning successful for request #"
                    + event.requestId());

        } catch (RestClientResponseException e) {
            System.err.println(
                    "Jira provisioning failed. HTTP status: "
                    + e.getStatusCode());

        } catch (Exception e) {
            System.err.println(
                    "Jira provisioning failed: "
                    + e.getClass().getSimpleName());
        }
    }
}
