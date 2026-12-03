# Start here: run NeuroForge locally

Use this guide for the signed-in HR, approver and employee portals. All terminal blocks below start in the repository root (`NeuroForge-EL`) unless the step says otherwise. Each laptop runs its own local database.

For a multi-laptop team demo, run one shared installation and sign into it from each device. See [shared team setup and the provisioning roadmap](docs/TEAM-INTEGRATION.md).

## First-time setup

### 1. Install the tools and get the project

Install Git, Python 3.13 or 3.14, MySQL Server 8 with the `mysql` command-line client, a Java 21 JDK, Maven 3.6.3 or newer, and Node.js 22.12+ with npm (Node 24 also works). Set `JAVA_HOME` to your installed JDK directory. In a new terminal, check `java -version`, `mvn -v`, `mysql --version`, `node -v` and `npm -v`. Maven should report Java 21 or newer.

```bash
git clone https://github.com/pabbisettynikhitha2007-ctrl/NeuroForge-EL.git
cd NeuroForge-EL
```

If you already cloned this repository, open its root folder. If you previously used the AI-only repository, clone this one alongside it.

### 2. Install the Python planner

On Windows, use PowerShell. Substitute `-3.13` if that is the Python version you installed.

```powershell
py -3.14 -m venv ai-service/.venv
.\ai-service\.venv\Scripts\python.exe -m pip install -r ai-service/requirements.lock.txt
```

On macOS/Linux, use your installed Python 3.13 or 3.14 executable.

```bash
python3.13 -m venv ai-service/.venv
ai-service/.venv/bin/python -m pip install -r ai-service/requirements.lock.txt
```

### 3. Initialize MySQL once

Start MySQL Server on port 3306. From the repository root, run `mysql -u root -p` and enter the MySQL administrator password set on **this** laptop. At the `mysql>` prompt, run the following on a **fresh database**. If `neuroforge` already exists, check its tables and data before continuing. An existing seeded portal uses the update instructions below.

```sql
CREATE DATABASE neuroforge CHARACTER SET utf8mb4;
USE neuroforge;
SOURCE database/schema.sql
SOURCE database/seed.sql
SELECT department, COUNT(*) AS employees FROM employee GROUP BY department;
EXIT
```

The initial counts are Engineering **5**, Finance **1**, and HR **1**. In MySQL Workbench, you can instead select the new schema, use **File > Open SQL Script**, and execute `schema.sql` followed by `seed.sql`.

### 4. Build the signed-in frontend and backend

From the repository root, run these commands in order. Continue to the next command after the preceding one succeeds. Maven copies the compiled React assets into the JAR.

```bash
npm --prefix frontend install
npm --prefix frontend run build
mvn -f backend/pom.xml package
```

Expect `BUILD SUCCESS` and `backend/target/backend-0.1.0.jar`. The JAR, `frontend/dist`, installed dependencies and local credentials are generated on each laptop.

### 5. Provision accounts and start the portals

On Windows:

```powershell
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py --setup
```

On macOS/Linux:

```bash
ai-service/.venv/bin/python backend/scripts/start-portals.py --setup
```

Enter your **MySQL administrator** username and password. Save the generated **MySQL service password** for `neuroforge_portal` and the individual **Web login** passwords privately. Setup prints web passwords when it first assigns them. Use the appropriate credential for each prompt:

| Where | Account |
| --- | --- |
| First-time provisioning | MySQL administrator, usually `root` |
| Launcher on subsequent starts | MySQL service account `neuroforge_portal` |
| Browser | `hr.operations`, `department.approver`, `security.approver`, or an employee from `EF-1001` to `EF-1007`, each with its own web password |

Setup starts the app immediately. After `Started NeuroForgeApplication`, open [the portal](http://localhost:8081). Leave the launcher terminal open. It runs both Spring Boot and the planner. Press **Ctrl+C** there to stop them.

## Update an existing installation

Use these steps for an ordinary clone of this repository with a working seeded portal. Run `git status` and save local work before updating. Stop the existing launcher with **Ctrl+C** so Maven can replace the JAR. From the repository root:

```powershell
git pull --ff-only origin main
.\ai-service\.venv\Scripts\python.exe -m pip install -r ai-service/requirements.lock.txt
npm --prefix frontend install
npm --prefix frontend run build
mvn -f backend/pom.xml package
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py
```

On macOS/Linux, use `ai-service/.venv/bin/python` for both Python commands and `backend/scripts/start-portals.py` for the launcher path. The five employee screens require a frontend and JAR rebuild. Existing portal installations retain their employee records and passwords. Apply the [provisioning migration and grants](#pilot-real-github-team-provisioning) before starting the new backend. Skip the full schema, seed and account setup on an existing database.

## Run the three login portals

For everyday starts, run just the launcher from the repository root:

```powershell
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py
```

On macOS/Linux run `ai-service/.venv/bin/python backend/scripts/start-portals.py`. Enter the saved `neuroforge_portal` service password. The portal opens at [localhost:8081](http://localhost:8081). The [planner health endpoint](http://127.0.0.1:8012/health) should report `backend_mode: http`.

Open your role card to sign in. Engineers enter an employee ID. HR and approver forms prefill the matching username, which you can edit. If the portal is still starting, use **Retry connection** on the form once the service is ready.

### Verify a role change

1. Sign in as `hr.operations`. Choose **Create access request**. For a fresh seed, select Ananya (`EF-1005`), target role **MANAGER**, today's effective date, Priya (`EF-1002`) as manager, **Permanent**, and a business justification. On a used database, choose an employee who is currently an Engineer.
2. Choose **Generate access plan**, then **Submit for approval**. Note the request number and **0/2** progress.
3. Sign in as `department.approver`, open the request and approve it. Repeat with `security.approver`. At **2/2** the request is approved.
4. In a separate browser profile, sign in as the affected employee and open **My applications > Code Repository**. It should still show **Access granted**.
5. As HR, choose **Apply change**. Within about seven seconds, the employee's open Code Repository should show **Access denied**. Open **Team Directory** to see **Access granted**. Review the actors and timestamps in the HR request's activity list.

Employee accounts can open **Code Repository, Project Tracker, Team Directory, HR Portal, and Finance & Expense**. HR Portal displays the employee's own record. The other four use sample app content.

## Try the GitHub membership preview on nikki

Build React and package the backend using step 4. Stop any portal launcher already using ports 8081 and 8012. In PowerShell, from the nikki checkout, run:

```powershell
$env:SPRING_PROFILES_ACTIVE = 'github-preview'
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py
```

You can also invoke the launcher using another NeuroForge virtual environment with the same planner dependencies. Use your existing MySQL service password. This feature uses the same reviewed snapshot JSON column as before. The backend also needs the new provisioning tables, even in preview mode.

Sign in to port 8081 as HR and choose Ananya Rao (EF-1005). If she is an Engineer, request a permanent move to Manager. If she is a Manager, request Engineer access. Generate the plan and find **GitHub team membership**. The fixture identifies account **ananya-demo** and team **neuroforge-demo/engineering-readers**. Submit the request and open the same request number as each approver. The reviewed membership should match the HR preview. After two approvals, external requests stay **APPROVED** with Apply disabled. You can still apply local-only changes such as Finance to HR.

The preview profile manages changes to GIT_READ. It includes a fixture account mapping only for EF-1005. Other employees who need GIT_READ added or removed will receive a missing-mapping message. To restore ordinary demo planning, stop the launcher, run `Remove-Item Env:SPRING_PROFILES_ACTIVE`, and restart. Previously reviewed external requests remain protected.

See [pilot setup](#pilot-real-github-team-provisioning) for the isolated regression check.

## Optional Groq prefill

Manual form entry works as soon as the portals start. For **Describe the request > Use AI to fill form**, use your own Groq key on the machine running the planner. Stop the launcher, then set the variables in the terminal you will restart it from. In Windows PowerShell, run this line on its own and paste the key at the hidden prompt:

```powershell
$groqSecret = Read-Host 'Groq API key' -AsSecureString
```

When the PowerShell prompt returns:

```powershell
$env:GROQ_API_KEY = [System.Net.NetworkCredential]::new('', $groqSecret).Password.Trim()
Remove-Variable groqSecret
$env:LLM_PROVIDER = 'groq'
$env:GROQ_MODEL = 'openai/gpt-oss-20b'
.\ai-service\.venv\Scripts\python.exe .\backend\scripts\start-portals.py
```

On macOS/Linux, set the three environment variables using the hidden-input instructions in [Groq setup](docs/GROQ_SETUP.md), then run the **portal launcher** in that same terminal. For the integrated app, the launcher starts the planner on 8012.

Open the [health endpoint](http://127.0.0.1:8012/health) and look for `"provider":"groq"` and `"configured":true`. To verify a live call, sign in as HR, enter **Move EF-1006 to MANAGER** for a seeded Engineer, and click **Use AI to fill form**. Successful prefill selects the employee and target role. A new terminal needs the variables set again.

## Development and handoff

| Task | How to run or verify it |
| --- | --- |
| React development | Leave the integrated launcher running. In another terminal at the repository root run `npm --prefix frontend run dev`. Open the URL printed by Vite. It proxies portal calls to Java on 8081. |
| Python planner tests | Run from `ai-service/` using `.\.venv\Scripts\python.exe -m unittest discover -s tests -v`. |
| Standalone planner development | From `ai-service/` use its virtual environment to run `python -m uvicorn app.main:app --reload --port 8002`. This opens the draft-only form. |
| Java directory integration | Follow the [directory check](backend/README.md#local-directory-integration-check). The signed-in portal gets its credentials through the launcher. |
| Gmail integration owner | Connect a committed pending request to email delivery for both approvers. Verify both inboxes receive the same request number and review link. Gmail delivery is pending; the current portal works independently. |

See the [handoff](docs/HANDOFF.md), [AI API schema](docs/ai-service.openapi.json), [Java contract](docs/BACKEND_CONTRACT.md), and [project instructions](AGENTS.md) before changing shared API fields. Each teammate uses their own GitHub access and local credentials.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Only the old employee cards appear | Stop the launcher, build React first, run Maven package, restart, and refresh port 8081. |
| MySQL reports error 1045 | For `--setup`, use the administrator password. For everyday starts, verify the service credential with `mysql -h 127.0.0.1 -u neuroforge_portal -p -D neuroforge -e "SELECT COUNT(*) FROM employee;"`. |
| Java reports `UnsupportedClassVersionError` | Point `JAVA_HOME` and the terminal's Java path at the installed JDK. Check both `java -version` and the Java version shown by `mvn -v`. |
| Port 8012 or 8081 is in use | Return to the earlier launcher's terminal and press Ctrl+C before starting another copy. |
| Groq configured but prefill fails | Read the message on the form. A rejected key needs a valid key in the launcher terminal and a restart. A rate-limit message requires waiting or using the manual form. |
| A teammate opens localhost and sees a different database | Each laptop's localhost serves that laptop's installation. Use separate browser profiles on the same machine for a shared local demo. |

## Pilot real GitHub team provisioning

This pilot covers one GitHub team mapped to `GIT_READ`. Use a team and employee account in an authorized test organization. The team must be managed directly in GitHub. Existing portal databases need this migration before running the new backend. As your MySQL administrator, select the portal database, then run:

```sql
SOURCE database/migration_add_provisioning.sql
GRANT SELECT, INSERT, UPDATE ON neuroforge.provisioning_job TO 'neuroforge_portal'@'localhost';
GRANT SELECT, INSERT, UPDATE ON neuroforge.provisioning_operation TO 'neuroforge_portal'@'localhost';
```

Substitute your database and runtime database user if they differ. A fresh installation already gets both tables from `schema.sql` and the launcher grants them during setup.

Make an external Spring properties file for the approved target mapping. Substitute the actual team and account IDs returned by GitHub. Map each employee who can receive or lose this entitlement. Increment the mapping version when an approved target changes.

```properties
pilot.github.version=1
pilot.github.connection-id=github-sandbox
pilot.github.organization=your-sandbox-organization
pilot.github.team-id=1234
pilot.github.team=engineering-readers
pilot.github.accounts.EF-1005.id=5678
pilot.github.accounts.EF-1005.login=your-sandbox-user
```

Set `SPRING_PROFILES_ACTIVE` to `github-live`. Set `SPRING_CONFIG_ADDITIONAL_LOCATION` to the external properties file (for example `file:/path/to/github-sandbox.properties`). Set `NEUROFORGE_GITHUB_TOKEN` from your deployment's secrets store. The token needs GitHub organization **Members: write** and access to the chosen test organization and team. Keep the token in the Java runtime environment. The bundled portal launcher strips it from the Python planner's environment. Run the normal app build and launch commands above. Use one of the preview or live profiles at a time.

As HR, submit a plan with a GitHub operation. After both approvals, select **Apply change**. The request displays provider verification progress. An invitation awaiting acceptance or a failed provider response pauses the job. After resolving the cause, choose **Retry provisioning** to resume it. When a job pauses, the app preserves completed operations and reserves the employee against competing Apply actions until the job completes. If the approved plan or its mappings have changed, restore the approved mapping or have the backend owner reconcile the provider and database state before clearing the reservation. This pilot has no automated compensation or cancellation.

To run the isolated preview and worker regression, package the app, set `JAVA_HOME`, put MySQL server binaries on `PATH`, and run `python backend/scripts/test-github-preview.py` with the planner environment. The test uses a disposable database and a loopback GitHub simulator.

## Pilot Jira Cloud group provisioning

Use an authorized Jira Cloud sandbox. Create a dedicated group that has the intended Jira project permissions in your test project, and choose an existing Atlassian test account. The Jira pilot reuses the [provisioning tables and grants](#pilot-real-github-team-provisioning). No additional migration is needed if those tables are already present.

Add these settings to an external Spring properties file. Replace the example IDs with your own. Use the canonical `atlassian.net` origin without a trailing slash. Set `cloud-id` for a scoped token and leave it empty for a classic unscoped account token. Map each employee whose requests can change `JIRA_EDIT`.

```properties
pilot.jira.version=1
pilot.jira.connection-id=jira-sandbox
pilot.jira.site=https://your-sandbox.atlassian.net
pilot.jira.cloud-id=
pilot.jira.group-id=your-test-group-id
pilot.jira.group=neuroforge-test-editors
pilot.jira.accounts.EF-1005.id=your-test-account-id
```

Set `SPRING_PROFILES_ACTIVE` to `jira-live`, or `github-live,jira-live` to enable both live connectors. Set `SPRING_CONFIG_ADDITIONAL_LOCATION` to the external properties file. Supply the Atlassian account email and API token at runtime using `NEUROFORGE_JIRA_EMAIL` and `NEUROFORGE_JIRA_TOKEN`. Keep the token out of the properties file, the frontend and the repository. For this Jira Cloud API, the integration identity needs site administration access for group writes and the global **Browse users and groups** permission for verification. Use the documented [group write scopes](https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-groups/) and [user group read scopes](https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-users/#api-rest-api-3-user-groups-get) for scoped tokens. See [Atlassian's API token instructions](https://support.atlassian.com/atlassian-account/docs/manage-api-tokens-for-your-atlassian-account/) and [Cloud ID lookup](https://support.atlassian.com/jira/kb/retrieve-my-atlassian-sites-cloud-id/).

In the portal, preview a role change that adds or removes `JIRA_EDIT` (such as Engineer to Finance in the seeded policies), approve it twice, then select **Apply change** as HR. Check that the request completes and that the employee's group membership and project permissions match the result in the sandbox. Repeat for the opposite change. Requests involving both providers reach **Applied** after both operations verify.


After packaging the backend, run this simulator check from the project root:

```bash
java -cp backend/target/backend-0.1.0.jar -Dloader.path=backend/target/test-classes -Dloader.main=com.neuroforge.provisioning.JiraConnectorSmoke org.springframework.boot.loader.launch.PropertiesLauncher
```

## Email employees after an access change

This opt-in demo sends an email to the affected employee after two approvals and a successful **Apply change**. It uses that employee's existing `app_user.email`. A change that grants `JIRA_EDIT` includes the shared Atlassian invitation link. Other applied changes send a notice without the link. A missing or duplicate email appears on the HR request as **Email required**. After HR corrects the address in the employee record, select **Retry employee email**.

On an existing database, run this once as the MySQL administrator. It preserves emails already saved in `app_user.email`.

```sql
USE neuroforge;
SOURCE /Users/shivani/NeuroForge/database/migration_add_access_email.sql
GRANT SELECT, INSERT, UPDATE ON neuroforge.access_email TO 'neuroforge_portal'@'localhost';
```

Use your checkout's path if different. For a fresh install, `schema.sql` already includes the email column and outbox table, and the launcher grants access during setup.

In the checkout, open the Git-ignored file `jira-invite.local.properties`. If it does not exist, create it locally with these entries and restrict its permissions with `chmod 600 jira-invite.local.properties`.

```properties
neuroforge.invite.url=
```

Paste the **generated Atlassian invitation link** after the first equals sign. The profile reuses the approval sender, `neuroforge.alerts@gmail.com`, and the existing `GMAIL_APP_PASSWORD` environment setting. Run the launcher from the same environment that supplied the approval sender's credentials. The launcher passes this settings file only to Spring Boot. The link stays out of portal responses and the email status view.

Run the demo with:

```zsh
export SPRING_PROFILES_ACTIVE=jira-invite
ai-service/.venv/bin/python backend/scripts/start-portals.py
```

In this profile, apply a change granting Jira access and check **Employee email** on the HR request. **Sent** means Gmail accepted the message. Check the employee's inbox and Jira separately for delivery and acceptance. The shared link is for the demo workspace, and anyone it is forwarded to can use it while it remains valid. Account discovery and acceptance verification are separate from this email flow. Use `jira-live` separately for the existing mapped-account membership connector.

Each applied request gets one email record. The worker skips a queued invitation if the grant has already been revoked. If Gmail rejects the sender credentials, correct them and retry from the HR request. If delivery is uncertain or the process stops during sending, check the sender's mailbox before attempting to resend outside NeuroForge.

Run the mock email check after packaging:

```bash
java -cp backend/target/backend-0.1.0.jar -Dloader.path=backend/target/test-classes -Dloader.main=com.neuroforge.notification.AccessEmailSmoke org.springframework.boot.loader.launch.PropertiesLauncher
```
