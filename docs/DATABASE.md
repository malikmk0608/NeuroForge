# Database

The [schema](../database/schema.sql) defines nine MySQL 8 InnoDB tables. [The seed](../database/seed.sql) supplies demo employee, policy, access, and login identity rows.

## Tables and constraints

| Table | Primary key | Foreign keys and other constraints |
| --- | --- | --- |
| `role_policy` | `role` | Positive `version`, default 1. |
| `permission` | `permission_code` | Catalog of permission codes. |
| `role_permission` | `(role, permission_code)` | References `role_policy.role` and `permission.permission_code`. |
| `employee` | `employee_code` | `role` references `role_policy`. Optional `manager_code` references another employee. `active` defaults to true and `version` is positive, default 1. |
| `employee_permission` | `(employee_code, permission_code)` | References `employee` and `permission`. |
| `app_user` | `username` | Optional unique `employee_code` references `employee`. `authority` is `EMPLOYEE`, `APPROVER`, or `HR`. `password_hash` and `email` are nullable. |
| `access_request` | Auto-increment `request_id` | `requester` references `app_user`. `employee_code` references `employee`. Optional `target_role` references `role_policy`. `(requester, idempotency_key)` is unique. |
| `request_approval` | `(request_id, approver)` | References `access_request` and `app_user`. Decision is `APPROVE` or `REJECT`. |
| `audit_log` | Auto-increment `audit_id` | Optional `request_id` references `access_request`. Required `actor` references `app_user`. Stores event type, JSON details, and timestamp. |

```mermaid
erDiagram
    ROLE_POLICY ||..o{ EMPLOYEE : defines_role
    EMPLOYEE o|..o{ EMPLOYEE : manages
    ROLE_POLICY ||--o{ ROLE_PERMISSION : defines
    PERMISSION ||--o{ ROLE_PERMISSION : includes
    EMPLOYEE ||--o{ EMPLOYEE_PERMISSION : holds
    PERMISSION ||--o{ EMPLOYEE_PERMISSION : assigns
    EMPLOYEE o|..o| APP_USER : links
    APP_USER ||..o{ ACCESS_REQUEST : requests
    EMPLOYEE ||..o{ ACCESS_REQUEST : concerns
    ROLE_POLICY o|..o{ ACCESS_REQUEST : targets
    ACCESS_REQUEST ||--o{ REQUEST_APPROVAL : receives
    APP_USER ||--o{ REQUEST_APPROVAL : decides
    ACCESS_REQUEST o|..o{ AUDIT_LOG : records
    APP_USER ||..o{ AUDIT_LOG : acts
```

## Role policies and employee assignments

`role_permission` defines a role's target permission set. `employee_permission` stores actual entitlements. The seed copies role permissions into employee assignments. For a role change, Grant is target minus current, Revoke is current minus target, and Retain is their intersection. Offboarding uses an empty target, so every current permission is revoked. Apply removes and inserts assignment rows as needed and leaves retained assignments in place.

The employee job role and portal authority serve different purposes. A change to `employee.role` updates the employee's policy and reporting manager. The sign-in authority is still read from `app_user.authority`.

## Workflow records and version checks

- `access_request` stores the reviewed JSON snapshot, effective date, expected employee version, and optional expected policy version. It starts at `PENDING_APPROVAL`, then can become `APPROVED`, `REJECTED`, or `APPLIED`. The Apply operation sets `applied_at`.
- `request_approval` records the deciding account, decision, and timestamp. Its composite key allows one decision per account per request. Java locks the request before recording a decision and evaluating its state.
- `audit_log` records `SUBMITTED`, `APPROVE`, `REJECT`, and `APPLIED` with their actors and timestamps. The workflow currently writes an empty object in `details`. State and audit changes commit together.
- At submission and Apply, Java locks the employee row, checks activity, current role and employee version, verifies the reporting manager, and reads current assignments under lock. For role changes it also checks the target policy version and reads its permissions under lock. It recomputes and compares the sorted permission delta against the stored or submitted snapshot.
- Apply increments the employee version. The workflow uses the stored policy version and policy contents for validation. This repository's portal has no policy-editing workflow to increment policy versions.

## Email-column migration

For a fresh database, use [first-time setup](../START_HERE.md#first-time-setup). The current schema already includes `app_user.email VARCHAR(254) DEFAULT NULL`.

For an existing seeded portal database, stop the launcher and back up the database. From the repository root, open the MySQL client with an authorized administrator account and run the migration.

```sql
USE neuroforge;
SOURCE database/migration_add_email.sql
SHOW COLUMNS FROM app_user LIKE 'email';
```

The [migration](../database/migration_add_email.sql) targets the `neuroforge` database. It checks `information_schema.COLUMNS` before issuing the `ALTER TABLE`. If the column exists, it prints a message. Existing rows and passwords are preserved, and added email values initially default to `NULL`. Configure demo recipient addresses through the [backend guide](../backend/README.md#configure-recipient-addresses).
