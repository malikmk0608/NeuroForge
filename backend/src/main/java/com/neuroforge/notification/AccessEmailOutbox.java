package com.neuroforge.notification;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccessEmailOutbox {
    public record Pending(long requestId, String actor, String recipient, String name,
                          String employee, String action, String role, boolean includeInvite) {}

    private final JdbcTemplate db;
    private final boolean enabled;

    public AccessEmailOutbox(JdbcTemplate db, @Value("${neuroforge.mail.enabled:false}") boolean enabled) {
        this.db = db;
        this.enabled = enabled;
    }

    public void enqueue(long id, String actor, JsonNode plan) {
        if (!enabled) return;
        String email = recipient(plan.path("employee_code").asText());
        boolean includeInvite = false;
        for (JsonNode grant : plan.at("/proposed_permissions/grant")) {
            if (grant.asText().equals("JIRA_EDIT")) includeInvite = true;
        }
        db.update("""
            INSERT INTO access_email(request_id,actor,recipient,include_jira_invitation,status,last_error)
            VALUES(?,?,?,?,?,?)
            """, id, actor, email, includeInvite, email == null ? "EMAIL_REQUIRED" : "QUEUED",
            email == null ? "A unique, valid employee email is required." : null);
        audit(id, actor, email == null ? "EMAIL_REQUIRED" : "EMAIL_QUEUED");
    }

    public void retry(long id, String actor) {
        if (!enabled) return;
        var employee = db.queryForList("""
            SELECT r.employee_code FROM access_request r JOIN access_email m ON m.request_id=r.request_id
            WHERE r.request_id=? AND m.status IN ('FAILED','EMAIL_REQUIRED')
            """, String.class, id).stream().findFirst();
        if (employee.isEmpty()) return;
        String email = recipient(employee.get());
        if (email == null) return;
        int changed = db.update("""
            UPDATE access_email SET recipient=?, status='QUEUED',last_error=NULL
            WHERE request_id=? AND status IN ('FAILED','EMAIL_REQUIRED')
            """, email, id);
        if (changed == 1) audit(id, actor, "EMAIL_REQUEUED");
    }

    public Map<String, Object> detail(long id) {
        if (!enabled) return Map.of();
        return db.queryForList("SELECT status,last_error,sent_at FROM access_email WHERE request_id=?", id)
            .stream().findFirst().orElse(Map.of());
    }

    public List<Pending> pending() {
        return db.query("""
            SELECT m.request_id,m.actor,m.recipient,e.name,e.employee_code,r.action,r.target_role,m.include_jira_invitation
            FROM access_email m JOIN access_request r ON r.request_id=m.request_id
            JOIN employee e ON e.employee_code=r.employee_code
            WHERE m.status='QUEUED' AND r.status='APPLIED' ORDER BY m.request_id LIMIT 10
            """, (row, index) -> new Pending(row.getLong(1), row.getString(2), row.getString(3), row.getString(4),
                row.getString(5), row.getString(6), row.getString(7), row.getBoolean(8)));
    }

    public boolean claim(long id) {
        return db.update("UPDATE access_email SET status='SENDING' WHERE request_id=? AND status='QUEUED'", id) == 1;
    }

    public boolean isCurrentRecipient(Pending pending) {
        return pending.recipient() != null && pending.recipient().equals(recipient(pending.employee()));
    }

    public boolean hasJiraAccess(String employee) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM employee_permission WHERE employee_code=? AND permission_code='JIRA_EDIT')
            """, Boolean.class, employee));
    }

    @Transactional
    public void finish(Pending pending, String status, String error) {
        int changed = db.update("""
            UPDATE access_email SET status=?,last_error=?,sent_at=IF(?='SENT',CURRENT_TIMESTAMP(6),NULL)
            WHERE request_id=? AND status='SENDING'
            """, status, error, status, pending.requestId());
        if (changed == 1) audit(pending.requestId(), pending.actor(),
            status.equals("EMAIL_REQUIRED") ? status : "EMAIL_" + status);
    }

    private String recipient(String employee) {
        var candidates = db.queryForList("""
            SELECT TRIM(u.email) FROM app_user u
            WHERE u.employee_code=? AND u.authority='EMPLOYEE' AND u.email IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM app_user other
                  WHERE other.username<>u.username AND LOWER(TRIM(other.email))=LOWER(TRIM(u.email)))
            """, String.class, employee);
        if (candidates.size() != 1) return null;
        String email = candidates.getFirst();
        try {
            var parsed = new InternetAddress(email, true);
            parsed.validate();
            return email.equals(parsed.getAddress()) ? email : null;
        } catch (AddressException invalid) {
            return null;
        }
    }

    private void audit(long id, String actor, String event) {
        db.update("INSERT INTO audit_log(request_id,actor,event_type,details) VALUES(?,?,?,JSON_OBJECT())",
            id, actor, event);
    }
}
