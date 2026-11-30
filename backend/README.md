
# MySQL Directory and Portal Service

For the packaged HR, approver and employee interface, use [the portal setup and login walkthrough](../START_HERE.md#run-the-three-login-portals). The read-only directory integration check below can still use its original MySQL reader account.

## Initialize a fresh local database

Start the MySQL client from the repository root using an authorized MySQL account. The client prompts privately for the password.

```powershell
mysql -u root -p
```

```sql
CREATE DATABASE neuroforge CHARACTER SET utf8mb4;
USE neuroforge;
SOURCE database/schema.sql;
SOURCE database/seed.sql;
SELECT department, role, COUNT(*)
FROM employee
GROUP BY department, role;
```

Use these scripts once on an empty database. Avoid rerunning them on existing IAM data.

The seed contains seven employees, seven employee identities, two approver identities and one HR operator identity. The identities have no seeded passwords. The four engineers report to Priya Patel. Each employee starts with a copy of their role's permissions.

## Upgrade an existing database

The Gmail notification integration introduces an email column in the app_user table.

For existing NeuroForge installations, run the following from the repository root:

```bash
mysql -u root -p
```

```sql
USE neuroforge;
SOURCE database/migration_add_email.sql;
```

The migration checks whether the email column already exists before adding it.

It preserves existing passwords, employee records, permissions, requests and audit history.

Fresh installations using the updated schema.sql already include the email column.

## Gmail Notification Integration

NeuroForge supports automated email notifications through Spring Boot Mail and Gmail SMTP.

### Notification workflow

| Event | Recipient |
|---|---|
| Request submitted | Department and Security approvers |
| First approval | Requesting HR operator |
| Second approval | Requesting HR operator |
| Request rejected | Requesting HR operator |
| Access change applied | Affected employee |

Notifications are delivered only after successful database transaction commits.

Email notifications do not grant access, approve requests or execute permission changes. All authorization and approval operations remain within the authenticated NeuroForge portal.

### Email service architecture

```text
AccessWorkflow.java
        |
        v
NotificationEvent.java
        |
        v
Successful database commit
        |
        v
NotificationListener.java
        |
        v
NotificationService.java
        |
        v
Gmail SMTP
        |
        v
Recipient inbox
```

### Configure recipient addresses

Email addresses are stored in the app_user table.

Configure the actual email addresses of authorized demonstration participants using MySQL.

```sql
USE neuroforge;

UPDATE app_user
SET email = 'hr@example.com'
WHERE username = 'hr.operations';

UPDATE app_user
SET email = 'department@example.com'
WHERE username = 'department.approver';

UPDATE app_user
SET email = 'security@example.com'
WHERE username = 'security.approver';

UPDATE app_user
SET email = 'employee@example.com'
WHERE username = 'EF-1004';
```

Replace the example addresses with the intended recipients' email addresses before executing these statements.

Verify the configuration:

```sql
SELECT username, authority, email
FROM app_user;
```

Accounts without a configured email address do not receive notifications.

Do not commit real participant email addresses to the repository.

### Gmail sender configuration

The backend uses Gmail SMTP with the following configuration:

| Property | Value |
|---|---|
| SMTP host | smtp.gmail.com |
| SMTP port | 587 |
| SMTP authentication | Enabled |
| STARTTLS | Required |
| Sender | neuroforge.alerts@gmail.com |
| Credential | GMAIL_APP_PASSWORD |

The Gmail sender account requires 2-Step Verification and an app password, where supported by Google.

The app password is supplied through an environment variable and must not be stored in source code.

### Configure credentials on macOS (zsh)

From the NeuroForge repository root:

```bash
read -s "GMAIL_APP_PASSWORD?Enter Gmail app password: "
export GMAIL_APP_PASSWORD
echo
```

Enter the generated app password when prompted.

The credential is available only in the current terminal environment and its child processes.

### Configure credentials on Windows (PowerShell 7.1+)

```powershell
$env:GMAIL_APP_PASSWORD = Read-Host "Enter Gmail app password" -MaskInput
```

Keep the same terminal open when launching NeuroForge.

Never commit app passwords, database passwords, authentication tokens or other secrets to GitHub.

### Build and run the authenticated portals

Build the backend from the repository root:

```bash
cd backend
mvn clean package -DskipTests
cd ..
```

On macOS or Linux, with the AI-service virtual environment installed:

```bash
ai-service/.venv/bin/python backend/scripts/start-portals.py
```

On Windows:

```powershell
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py
```

Enter the existing MySQL service password when prompted.

For first-time provisioning, follow the instructions in START_HERE.md.

Do not rerun account provisioning during normal application restarts.

Open:

http://localhost:8081

### Verify email notifications

1. Sign in as HR Operations.
2. Create a valid permanent role-change request.
3. Submit the request for approval.
4. Verify that both approvers receive notification emails.
5. Approve the request using the Department Approver account.
6. Verify that HR receives the first approval notification.
7. Approve the request using the Security Approver account.
8. Verify that HR receives the completed approval notification.
9. Apply the change after the effective date has arrived.
10. Verify that the affected employee receives an access update email.

A rejected request should notify the requesting HR operator without applying permission changes.

### Notification security and reliability

- Gmail credentials are supplied through environment variables.
- SMTP communication requires STARTTLS.
- Notifications are triggered after successful database commits.
- Failed email delivery is logged.
- SMTP failures do not reverse committed access changes.
- Normal idempotent request retries do not generate duplicate submission notifications.
- Repeated application of an already applied request does not trigger another access update notification.
- Gmail credentials are excluded from the FastAPI subprocess environment.

### Current limitations

- Automatic notification retries are not implemented.
- Persistent notification delivery tracking is not implemented.
- Email delivery depends on network availability and Gmail SMTP availability.
- Recipient email addresses must currently be configured through MySQL.
- Successful SMTP submission does not guarantee inbox delivery.
- Notifications are sent synchronously after transaction commit, which may increase request response time.
- The updated database migration and fresh installation workflow require additional cross-machine testing.

## Run and verify

These commands are for the standalone directory API.

The [signed-in portals](../START_HERE.md#first-time-setup) have their own local session login and launcher.

For a standalone directory run, use Maven 3.6.3+ and a JDK supporting Java 21.

Configure DB_USER and DB_PASSWORD privately for a database account with SELECT privileges.

DB_URL defaults to jdbc:mysql://127.0.0.1:3306/neuroforge.

IAM_ISSUER is the trusted OpenID Connect issuer URL for external caller tokens. Supply it and a valid access token for audience neuroforge and scope iam.plan to exercise that API.

```powershell
cd backend
mvn package
mvn spring-boot:run
```

From a separate PowerShell session with a privately configured delegated token:

```powershell
$headers = @{ Authorization = "Bearer $env:NEUROFORGE_ACCESS_TOKEN" }

Invoke-RestMethod http://127.0.0.1:8081/api/employees -Headers $headers

Invoke-RestMethod http://127.0.0.1:8081/api/employees/EF-1005 -Headers $headers

Invoke-RestMethod http://127.0.0.1:8081/api/roles/MANAGER/permissions -Headers $headers
```

For standalone Python HTTP mode set BACKEND_MODE=http and BACKEND_BASE_URL=http://127.0.0.1:8081 before starting FastAPI.

Include the same Authorization header in the request to FastAPI.

The portal launcher supplies the HTTP-mode settings and Java delegates signed-in planner calls.

Request creation, approval, Apply and Gmail notifications are available through the authenticated portal.

## Local directory integration check

With the JAR built, Node 22+, JAVA_HOME, DB_USER and DB_PASSWORD set, run:

```powershell
node .\scripts\check-directory.mjs
```

Run this command from backend.

This starts a temporary backend on a loopback port, exercises anonymous and signed directory requests against MySQL, lists the returned employees, then stops the test process.

It supplies an ephemeral local test issuer for this child process only. Testing user login with the team's real issuer is separate.
