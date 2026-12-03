package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class ConnectorRegistry {
    private final Map<String, ApplicationConnector> connectors;

    public ConnectorRegistry(List<ApplicationConnector> connectors) {
        this.connectors = connectors.stream().collect(Collectors.toUnmodifiableMap(
            ApplicationConnector::provider, Function.identity()));
    }

    public boolean supports(JsonNode operations) {
        return !operations.isEmpty() && operations.isArray() &&
            java.util.stream.StreamSupport.stream(operations.spliterator(), false)
                .allMatch(operation -> connectors.containsKey(operation.path("provider").asText()));
    }

    public ApplicationConnector connector(JsonNode operation) {
        var connector = connectors.get(operation.path("provider").asText());
        if (connector == null) throw new ProvisioningException("The approved provider is unavailable.");
        return connector;
    }
}
