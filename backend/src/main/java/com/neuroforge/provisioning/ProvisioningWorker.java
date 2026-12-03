package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neuroforge.service.AccessWorkflow;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@EnableScheduling
@Profile("!github-preview")
@ConditionalOnProperty(name = "provisioning.enabled", havingValue = "true")
public class ProvisioningWorker {
    private static final Logger LOG = LoggerFactory.getLogger(ProvisioningWorker.class);
    private final JdbcTemplate db;
    private final ProvisioningJobs jobs;
    private final ConnectorRegistry connectors;
    private final AccessWorkflow workflow;
    private final ObjectMapper json;

    public ProvisioningWorker(JdbcTemplate db, ProvisioningJobs jobs, ConnectorRegistry connectors,
                              AccessWorkflow workflow, ObjectMapper json) {
        this.db = db;
        this.jobs = jobs;
        this.connectors = connectors;
        this.workflow = workflow;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${provisioning.poll-ms:3000}")
    public void runOnce() {
        // A connection-scoped lock serializes workers across backend processes.
        // It is held without a transaction during provider calls.
        db.execute((ConnectionCallback<Void>) connection -> {
            if (!lock(connection, "SELECT GET_LOCK(SHA2(CONCAT(DATABASE(), ':neuroforge'), 256), 0)")) return null;
            try {
                jobs.nextJobs().forEach(this::process);
            } finally {
                if (!lock(connection, "SELECT RELEASE_LOCK(SHA2(CONCAT(DATABASE(), ':neuroforge'), 256))")) {
                    throw new SQLException("Could not release provisioning worker lock");
                }
            }
            return null;
        });
    }

    private static boolean lock(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            return result.next() && result.getInt(1) == 1;
        }
    }

    private void process(long id) {
        try {
            var approved = workflow.validateProvisioning(id);
            for (var pending : jobs.pending(id)) {
                var operation = json.readTree(pending.payload());
                if (!operation.equals(approved.path(pending.sequence()))) {
                    throw new ProvisioningException("The queued operation differs from the approved plan.");
                }
                jobs.recordAttempt(id, pending.sequence());
                connectors.connector(operation).applyAndVerify(operation);
                jobs.markVerified(id, pending.sequence());
            }
            workflow.finishProvisioning(id);
        } catch (ProvisioningException failure) {
            jobs.fail(id, failure.getMessage());
        } catch (ResponseStatusException failure) {
            jobs.fail(id, "The approved plan could not be revalidated. Review the request and its mappings.");
        } catch (IOException failure) {
            jobs.fail(id, "The stored provisioning operation is invalid.");
        } catch (RuntimeException failure) {
            LOG.error("Provisioning request {} paused after {}", id, failure.getClass().getSimpleName());
            jobs.fail(id, "Provisioning stopped unexpectedly. Check the service before retrying.");
        }
    }
}
