package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ProvisioningJobs {
    private final JdbcTemplate db;

    public ProvisioningJobs(JdbcTemplate db) {
        this.db = db;
    }

    public String state(long id) {
        return db.queryForList("SELECT state FROM provisioning_job WHERE request_id=?", String.class, id)
            .stream().findFirst().orElse("");
    }

    public boolean reservedByAnotherRequest(String employee, long requestId) {
        return !db.queryForList("""
            SELECT request_id FROM provisioning_job WHERE active_employee_code=? AND request_id<>? FOR UPDATE
            """, employee, requestId).isEmpty();
    }

    public void enqueue(long id, String employee, String actor, JsonNode operations) {
        db.update("INSERT INTO provisioning_job(request_id,active_employee_code,requested_by) VALUES(?,?,?)",
            id, employee, actor);
        for (int i = 0; i < operations.size(); i++) {
            db.update("INSERT INTO provisioning_operation(request_id,sequence_number,operation) VALUES(?,?,?)",
                id, i, operations.get(i).toString());
        }
        audit(id, actor, "PROVISIONING_QUEUED");
    }

    public void retry(long id, String actor) {
        db.update("UPDATE provisioning_job SET state='QUEUED',last_error=NULL WHERE request_id=? AND state='FAILED'", id);
        audit(id, actor, "PROVISIONING_RETRIED");
    }

    public List<Long> nextJobs() {
        return db.queryForList("SELECT request_id FROM provisioning_job WHERE state='QUEUED' ORDER BY request_id LIMIT 1",
            Long.class);
    }

    public record Operation(int sequence, String payload) {}

    public List<Operation> pending(long id) {
        return db.query("""
            SELECT sequence_number,operation FROM provisioning_operation
            WHERE request_id=? AND verified_at IS NULL ORDER BY sequence_number
            """, (row, number) -> new Operation(row.getInt(1), row.getString(2)), id);
    }

    public int verifiedCount(long id) {
        return db.queryForObject("""
            SELECT COUNT(*) FROM provisioning_operation WHERE request_id=? AND verified_at IS NOT NULL
            """, Integer.class, id);
    }

    public void recordAttempt(long id, int sequence) {
        db.update("UPDATE provisioning_operation SET attempts=attempts+1 WHERE request_id=? AND sequence_number=?",
            id, sequence);
    }

    public void markVerified(long id, int sequence) {
        db.update("""
            UPDATE provisioning_operation SET verified_at=CURRENT_TIMESTAMP(6) WHERE request_id=? AND sequence_number=?
            """, id, sequence);
    }

    @Transactional
    public void fail(long id, String message) {
        db.update("UPDATE provisioning_job SET state='FAILED',last_error=? WHERE request_id=? AND state='QUEUED'",
            message, id);
        audit(id, actor(id), "PROVISIONING_FAILED");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(long id) {
        db.update("UPDATE provisioning_job SET state='COMPLETED',active_employee_code=NULL WHERE request_id=?", id);
    }

    public String actor(long id) {
        return db.queryForObject("SELECT requested_by FROM provisioning_job WHERE request_id=?", String.class, id);
    }

    public Map<String, Object> detail(long id) {
        return db.queryForList("""
            SELECT state,last_error,
              (SELECT COUNT(*) FROM provisioning_operation WHERE request_id=job.request_id) AS total,
              (SELECT COUNT(*) FROM provisioning_operation WHERE request_id=job.request_id AND verified_at IS NOT NULL)
                AS verified
            FROM provisioning_job job WHERE request_id=?
            """, id).stream().findFirst().orElse(Map.of());
    }

    private void audit(long id, String actor, String event) {
        db.update("INSERT INTO audit_log(request_id,actor,event_type,details) VALUES(?,?,?,JSON_OBJECT())",
            id, actor, event);
    }
}
