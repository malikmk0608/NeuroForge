package com.neuroforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExternalAccessPreview {
    private final GitHubPreview github;
    private final JiraPreview jira;

    public ExternalAccessPreview(GitHubPreview github, JiraPreview jira) {
        this.github = github;
        this.jira = jira;
    }

    public ArrayNode resolve(String employee, JsonNode permissions) {
        return github.resolve(employee, permissions).addAll(jira.resolve(employee, permissions));
    }

    public void verify(JsonNode plan) {
        var expected = resolve(plan.path("employee_code").asText(), plan.path("proposed_permissions"));
        var reviewed = plan.get("external_operations");
        if (reviewed == null ? !expected.isEmpty() : !expected.equals(reviewed)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "An external mapping differs from the reviewed plan. Generate a fresh plan for approval.");
        }
    }
}
