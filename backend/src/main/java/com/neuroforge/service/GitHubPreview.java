package com.neuroforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GitHubPreview {
    private final Environment settings;
    private final ObjectMapper json;

    public GitHubPreview(Environment settings, ObjectMapper json) {
        this.settings = settings;
        this.json = json;
    }

    private String required(String key, String description) {
        String value = settings.getProperty("pilot.github." + key, "").strip();
        if (value.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Missing GitHub " + description + ".");
        }
        return value;
    }

    public ArrayNode resolve(String employee, JsonNode permissions) {
        ArrayNode operations = json.createArrayNode();
        if (!settings.getProperty("pilot.github.enabled", Boolean.class, false)) return operations;
        // This pilot manages one entitlement. Retained access requires no membership change.
        for (String change : new String[]{"grant", "revoke"}) {
            for (JsonNode permission : permissions.path(change)) {
                if (!"GIT_READ".equals(permission.asText())) continue;
                var op = operations.addObject();
                op.put("provider", "GITHUB");
                op.put("employee_code", employee);
                op.put("permission", "GIT_READ");
                op.put("membership", change.equals("grant") ? "PRESENT" : "ABSENT");
                op.put("connection_id", required("connection-id", "connection mapping"));
                op.put("organization", required("organization", "organization mapping"));
                op.put("team_id", required("team-id", "team ID for GIT_READ"));
                op.put("team", required("team", "team name for GIT_READ"));
                op.put("account_id", required("accounts." + employee + ".id", "account ID for " + employee));
                op.put("account", required("accounts." + employee + ".login", "account login for " + employee));
                op.put("mapping_version", required("version", "mapping version"));
            }
        }
        return operations;
    }

    public void verify(JsonNode plan) {
        var expected = resolve(plan.path("employee_code").asText(), plan.path("proposed_permissions"));
        var reviewed = plan.get("external_operations");
        if (reviewed == null ? !expected.isEmpty() : !expected.equals(reviewed)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "The GitHub mapping differs from the reviewed plan. Generate and submit a fresh plan for approval.");
        }
    }
}
