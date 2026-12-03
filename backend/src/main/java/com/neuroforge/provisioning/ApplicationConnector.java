package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.JsonNode;

public interface ApplicationConnector {
    String provider();

    /**
     * Bring the approved target to its desired state. Return only after reading
     * the provider state back successfully. Repeating the operation must be safe.
     */
    void applyAndVerify(JsonNode operation) throws ProvisioningException;
}
