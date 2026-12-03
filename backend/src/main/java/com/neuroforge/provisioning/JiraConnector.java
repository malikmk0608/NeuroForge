package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!github-preview")
@ConditionalOnProperty(name = {"provisioning.enabled", "provisioning.jira.enabled"}, havingValue = "true")
public class JiraConnector implements ApplicationConnector {
    private final ObjectMapper json;
    private final String authorization;
    private final URI testEndpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Autowired
    public JiraConnector(ObjectMapper json, @Value("${neuroforge.jira.email:}") String email,
                         @Value("${neuroforge.jira.token:}") String token) {
        this(json, email, token, null);
    }

    JiraConnector(ObjectMapper json, String email, String token, URI testEndpoint) {
        if (email.isBlank() || email.contains(":") || token.isBlank()) {
            throw new IllegalArgumentException("Set NEUROFORGE_JIRA_EMAIL and NEUROFORGE_JIRA_TOKEN.");
        }
        this.json = json;
        this.testEndpoint = testEndpoint;
        this.authorization = "Basic " + Base64.getEncoder()
            .encodeToString((email + ":" + token).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String provider() {
        return "JIRA";
    }

    @Override
    public void applyAndVerify(JsonNode operation) {
        URI base = endpoint(operation);
        String id = operation.path("account_id").asText();
        String group = operation.path("group_id").asText();
        String desired = operation.path("membership").asText();
        require(!id.isBlank() && !group.isBlank(), "The approved Jira account or group ID is missing.");
        require(desired.equals("PRESENT") || desired.equals("ABSENT"), "The approved Jira membership is invalid.");

        verifyGroup(base, group, operation.path("group").asText());
        boolean present = isMember(base, id, group);
        boolean shouldBePresent = desired.equals("PRESENT");
        if (present == shouldBePresent) return;

        String membershipPath = "/group/user?groupId=" + encode(group);
        if (shouldBePresent) {
            var response = request(base, "POST", membershipPath, json.createObjectNode().put("accountId", id).toString());
            require(response.statusCode() == 201, "Jira could not add group membership (HTTP " + response.statusCode() + ").");
        } else {
            var response = request(base, "DELETE", membershipPath + "&accountId=" + encode(id), null);
            require(response.statusCode() == 200, "Jira could not remove group membership (HTTP " + response.statusCode() + ").");
        }
        require(isMember(base, id, group) == shouldBePresent, "Jira did not confirm the approved group membership.");
    }

    private URI endpoint(JsonNode operation) {
        String site = operation.path("site").asText();
        String cloudId = operation.path("cloud_id").asText();
        require(site.matches("https://[a-z0-9][a-z0-9-]*\\.atlassian\\.net"),
            "The approved Jira site must be an HTTPS Atlassian Cloud site origin.");
        require(cloudId.isEmpty() || cloudId.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"),
            "The approved Jira cloud ID is invalid.");
        if (testEndpoint != null) return testEndpoint;
        return URI.create(cloudId.isEmpty() ? site : "https://api.atlassian.com/ex/jira/" + cloudId);
    }

    private boolean isMember(URI base, String account, String group) {
        var response = request(base, "GET", "/user/groups?accountId=" + encode(account), null);
        require(response.statusCode() == 200, "Jira could not read the user's groups (HTTP " + response.statusCode() + ").");
        var groups = readJson(response);
        require(groups.isArray(), "Jira returned an invalid group list.");
        boolean member = false;
        for (var item : groups) {
            require(item.path("groupId").isTextual() && !item.path("groupId").asText().isBlank(),
                "Jira returned a group with no ID.");
            member |= group.equals(item.path("groupId").asText());
        }
        return member;
    }

    private void verifyGroup(URI base, String id, String name) {
        var response = request(base, "GET", "/group/bulk?groupId=" + encode(id), null);
        require(response.statusCode() == 200, "Jira could not verify the approved group (HTTP " + response.statusCode() + ").");
        var groups = readJson(response).path("values");
        require(groups.isArray() && groups.size() == 1 && id.equals(groups.get(0).path("groupId").asText())
                && name.equals(groups.get(0).path("name").asText()), "Jira could not verify the approved group ID and name.");
    }

    private JsonNode readJson(HttpResponse<String> response) {
        try {
            var body = json.readTree(response.body());
            require(body != null, "Jira returned an invalid response.");
            return body;
        } catch (IOException error) {
            throw new ProvisioningException("Jira returned an invalid response.");
        }
    }

    private HttpResponse<String> request(URI base, String method, String path, String body) {
        var request = HttpRequest.newBuilder(URI.create(base + "/rest/api/3" + path))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", authorization)
            .header("Accept", "application/json");
        if (body != null) request.header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ProvisioningException("The Jira request was interrupted. Retry to check the provider state.");
        } catch (IOException error) {
            throw new ProvisioningException("Jira could not be reached. Retry to check the provider state.");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ProvisioningException(message);
    }
}
