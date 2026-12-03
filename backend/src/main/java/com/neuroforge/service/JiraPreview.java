package com.neuroforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JiraPreview {
    private final Environment settings;
    private final ObjectMapper json;

    public JiraPreview(Environment settings, ObjectMapper json) {
        this.settings = settings;
        this.json = json;
    }

    public ArrayNode resolve(String employee, JsonNode permissions) {
        var operations = json.createArrayNode();
        if (!settings.getProperty("pilot.jira.enabled", Boolean.class, false)) return operations;
        for (String change : new String[]{"grant", "revoke"}) {
            for (JsonNode permission : permissions.path(change)) {
                if (!"JIRA_EDIT".equals(permission.asText())) continue;
                var operation = operations.addObject();
                operation.put("provider", "JIRA");
                operation.put("employee_code", employee);
                operation.put("permission", "JIRA_EDIT");
                operation.put("membership", change.equals("grant") ? "PRESENT" : "ABSENT");
                operation.put("connection_id", required("connection-id"));
                operation.put("site", required("site"));
                operation.put("cloud_id", settings.getProperty("pilot.jira.cloud-id", "").strip());
                operation.put("group_id", required("group-id"));
                operation.put("group", required("group"));
                operation.put("account_id", required("accounts." + employee + ".id"));
                operation.put("mapping_version", required("version"));
            }
        }
        return operations;
    }

    private String required(String key) {
        String value = settings.getProperty("pilot.jira." + key, "").strip();
        if (value.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Missing Jira mapping for " + key + ".");
        }
        return value;
    }
}
