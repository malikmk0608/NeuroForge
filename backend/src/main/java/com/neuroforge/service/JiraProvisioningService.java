
package com.neuroforge.service;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClientResponseException;

import jakarta.annotation.PostConstruct;

import java.util.Map;
import java.util.List;

@Service
public class JiraProvisioningService {

    @Value("${jira.email}")
    private String email;

    @Value("${jira.api-token}")
    private String apiToken;

    @Value("${jira.cloud-id}")
    private String cloudId;

    @Value("${jira.base-url:https://api.atlassian.com/ex/jira}")
    private String baseUrl;

    private final RestClient restClient;

    public JiraProvisioningService() {
        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    // Check whether credentials are configured
    public boolean isConfigured() {
        return !email.isBlank()
                && !apiToken.isBlank()
                && !cloudId.isBlank();
    }

    // Construct the Jira API URL
    private String apiUrl(String endpoint) {
        return baseUrl + "/" + cloudId
                + "/rest/api/3" + endpoint;
    }

    // Test Jira authentication
    public String testConnection() {
        return restClient.get()
                .uri(apiUrl("/myself"))
                .headers(h -> h.setBasicAuth(email, apiToken))
                .retrieve()
                .body(String.class);
    }

    // Retrieve Jira projects
    public String getProjects() {
        return restClient.get()
                .uri(apiUrl("/project/search"))
                .headers(h -> h.setBasicAuth(email, apiToken))
                .retrieve()
                .body(String.class);
    }

    // Retrieve Jira users
    public String getUsers() {
        return restClient.get()
                .uri(apiUrl("/users/search"))
                .headers(h -> h.setBasicAuth(email, apiToken))
                .retrieve()
                .body(String.class);
    }

    // Invite an employee to Jira
    public String inviteUser(String employeeEmail) {

        if (!isConfigured()) {
            throw new IllegalStateException(
                    "Jira credentials are missing");
        }

        if (employeeEmail == null || employeeEmail.isBlank()) {
            throw new IllegalArgumentException(
                    "Employee email is required");
        }

        Map<String, Object> requestBody = Map.of(
                "emailAddress", employeeEmail,
                "products", List.of("jira-software")
        );

        return restClient.post()
                .uri(apiUrl("/user"))
                .headers(h -> h.setBasicAuth(email, apiToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);
    }

    // Temporary startup connectivity test
    @PostConstruct
    public void verifyJiraConnection() {

        if (!isConfigured()) {
            System.out.println("Jira credentials missing.");
            return;
        }

        try {
            testConnection();
            System.out.println("Jira connection successful!");

        } catch (RestClientResponseException e) {
            System.out.println(
                    "Jira connection failed. HTTP status: "
                    + e.getStatusCode());

        } catch (Exception e) {
            System.out.println(
                    "Jira connection failed: "
                    + e.getClass().getSimpleName());
        }
    }
}
