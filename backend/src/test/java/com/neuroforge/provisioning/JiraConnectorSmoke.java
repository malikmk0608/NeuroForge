package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import com.neuroforge.service.ExternalAccessPreview;
import com.neuroforge.service.GitHubPreview;
import com.neuroforge.service.JiraPreview;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.web.server.ResponseStatusException;

public class JiraConnectorSmoke {
    public static void main(String[] args) throws Exception {
        var json = new ObjectMapper();
        var membership = new AtomicBoolean();
        var writes = new AtomicInteger();
        var denyReads = new AtomicBoolean();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/rest/api/3", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String query = exchange.getRequestURI().getRawQuery();
                check(exchange.getRequestHeaders().getFirst("Authorization").startsWith("Basic "));
                if (path.endsWith("/group/bulk")) {
                    check(query.equals("groupId=group-123"));
                    reply(exchange, 200, "{\"values\":[{\"groupId\":\"group-123\",\"name\":\"test-editors\"}]}");
                } else if (path.endsWith("/user/groups")) {
                    check(query.equals("accountId=sample%3Aaccount"));
                    if (denyReads.get()) reply(exchange, 403, "{}");
                    else reply(exchange, 200, membership.get() ? "[{\"groupId\":\"group-123\"}]" : "[]");
                } else if (exchange.getRequestMethod().equals("POST")) {
                    check(path.endsWith("/group/user") && query.equals("groupId=group-123"));
                    check(json.readTree(exchange.getRequestBody()).path("accountId").asText().equals("sample:account"));
                    writes.incrementAndGet();
                    membership.set(true);
                    reply(exchange, 201, "{}");
                } else if (exchange.getRequestMethod().equals("DELETE")) {
                    check(path.endsWith("/group/user") && query.equals("groupId=group-123&accountId=sample%3Aaccount"));
                    writes.incrementAndGet();
                    membership.set(false);
                    reply(exchange, 503, "{}");
                } else {
                    reply(exchange, 404, "{}");
                }
            }
        });
        server.start();
        try {
            var connector = new JiraConnector(json, "demo@example.test", "synthetic-token",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var set = new StandardEnvironment();
            set.getPropertySources().addFirst(new MapPropertySource("jira-test", java.util.Map.of(
                "pilot.jira.enabled", "true", "pilot.jira.version", "1", "pilot.jira.connection-id", "test",
                "pilot.jira.site", "https://demo.atlassian.net", "pilot.jira.group-id", "group-123",
                "pilot.jira.group", "test-editors", "pilot.jira.accounts.EF-1005.id", "sample:account")));
            var preview = new ExternalAccessPreview(new GitHubPreview(set, json), new JiraPreview(set, json));
            var delta = json.readTree("{\"grant\":[\"JIRA_EDIT\"],\"revoke\":[],\"retain\":[]}");
            var operations = preview.resolve("EF-1005", delta);
            check(operations.size() == 1);
            var operation = operations.get(0).deepCopy();
            var approved = json.createObjectNode().put("employee_code", "EF-1005");
            approved.set("proposed_permissions", delta);
            approved.set("external_operations", operations);
            preview.verify(approved);
            ((com.fasterxml.jackson.databind.node.ObjectNode) operations.get(0)).put("account_id", "other");
            try {
                preview.verify(approved);
                throw new AssertionError("Accepted a changed account");
            } catch (ResponseStatusException expected) {
                check(expected.getStatusCode().value() == 409);
            }

            connector.applyAndVerify(operation);
            connector.applyAndVerify(operation);
            check(membership.get() && writes.get() == 1);
            ((com.fasterxml.jackson.databind.node.ObjectNode) operation).put("membership", "ABSENT");
            expectFailure(connector, operation, "503");
            connector.applyAndVerify(operation);
            check(!membership.get() && writes.get() == 2);
            denyReads.set(true);
            expectFailure(connector, operation, "403");
            check(writes.get() == 2);
        } finally {
            server.stop(0);
        }
        System.out.println("PASS Jira mapping and tamper check, grant, uncertain revoke, retry and forbidden read.");
    }

    private static void expectFailure(JiraConnector connector, com.fasterxml.jackson.databind.JsonNode operation, String status) {
        try {
            connector.applyAndVerify(operation);
            throw new AssertionError("Expected HTTP " + status);
        } catch (ProvisioningException expected) {
            check(expected.getMessage().contains(status));
        }
    }

    private static void reply(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Jira connector regression");
    }
}
