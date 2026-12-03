package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!github-preview")
@ConditionalOnProperty(name = {"provisioning.enabled", "provisioning.github.enabled"}, havingValue = "true")
public class GitHubConnector implements ApplicationConnector {
    private final ObjectMapper json;
    private final String token;
    private final URI baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Autowired
    public GitHubConnector(ObjectMapper json, @Value("${neuroforge.github.token:}") String token) {
        this(json, token, URI.create("https://api.github.com"));
    }

    GitHubConnector(ObjectMapper json, String token, URI baseUrl) {
        if (token.isBlank()) throw new IllegalArgumentException("Set NEUROFORGE_GITHUB_TOKEN before enabling GitHub.");
        this.json = json;
        this.token = token;
        this.baseUrl = baseUrl;
    }

    @Override
    public String provider() {
        return "GITHUB";
    }

    @Override
    public void applyAndVerify(JsonNode operation) {
        String org = slug(operation, "organization");
        String team = slug(operation, "team");
        String login = slug(operation, "account");
        String teamId = providerId(operation, "team_id");
        String accountId = providerId(operation, "account_id");
        String desired = operation.path("membership").asText();
        require(desired.equals("PRESENT") || desired.equals("ABSENT"), "The approved GitHub membership is invalid.");

        String teamPath = "/orgs/" + org + "/teams/" + team;
        var teamResponse = send("GET", teamPath);
        require(teamResponse.statusCode() == 200 && body(teamResponse).path("id").asText().equals(teamId),
            "GitHub could not verify the approved team ID.");
        var accountResponse = send("GET", "/users/" + login);
        require(accountResponse.statusCode() == 200 && body(accountResponse).path("id").asText().equals(accountId),
            "GitHub could not verify the approved account ID.");

        String path = teamPath + "/memberships/" + login;
        String state = membership(path);
        if (desired.equals("PRESENT") && state.equals("ABSENT")) {
            var response = send("PUT", path);
            require(response.statusCode() == 200, "GitHub could not grant team access (HTTP " + response.statusCode() + ").");
            state = membership(path);
        } else if (desired.equals("ABSENT") && !state.equals("ABSENT")) {
            var response = send("DELETE", path);
            require(response.statusCode() == 204 || response.statusCode() == 404,
                "GitHub could not revoke team access (HTTP " + response.statusCode() + ").");
            state = membership(path);
        }
        require(!state.equals("PENDING"), "The GitHub invitation is pending. Retry after the employee accepts it.");
        require(desired.equals(state), "GitHub did not confirm the approved membership state.");
    }

    private String membership(String path) {
        var response = send("GET", path);
        if (response.statusCode() == 404) return "ABSENT";
        require(response.statusCode() == 200, "GitHub could not read membership (HTTP " + response.statusCode() + ").");
        return switch (body(response).path("state").asText()) {
            case "active" -> "PRESENT";
            case "pending" -> "PENDING";
            default -> throw new ProvisioningException("GitHub returned an unknown membership state.");
        };
    }

    private static String slug(JsonNode operation, String field) {
        String value = operation.path(field).asText();
        require(value.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,99}"), "A GitHub target mapping is invalid.");
        return value;
    }

    private static String providerId(JsonNode operation, String field) {
        String value = operation.path(field).asText();
        require(value.matches("[1-9][0-9]{0,19}"), "The GitHub target must have a numeric provider ID.");
        return value;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ProvisioningException(message);
    }

    private JsonNode body(HttpResponse<String> response) {
        try {
            var result = json.readTree(response.body());
            require(result != null && result.isObject(), "GitHub returned an invalid response.");
            return result;
        } catch (IOException error) {
            throw new ProvisioningException("GitHub returned an invalid response.");
        }
    }

    private HttpResponse<String> send(String method, String path) {
        var request = HttpRequest.newBuilder(baseUrl.resolve(path))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", "Bearer " + token)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28");
        if (method.equals("PUT")) request.header("Content-Type", "application/json");
        request.method(method, method.equals("PUT")
            ? HttpRequest.BodyPublishers.ofString("{\"role\":\"member\"}")
            : HttpRequest.BodyPublishers.noBody());
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ProvisioningException("The GitHub request was interrupted. Retry to check the provider state.");
        } catch (IOException error) {
            throw new ProvisioningException("GitHub could not be reached. Retry to check the provider state.");
        }
    }
}
