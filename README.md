# NeuroForge

NeuroForge is an identity and access management prototype for employee role changes and departures. Its operating principle is **AI proposes. Humans approve. Java executes.**

When an employee changes teams or leaves, someone must decide which permissions to add, remove, and keep. Manual reconciliation makes it easy to leave outdated access in place or remove access the employee still needs. NeuroForge compares current assignments with the target role policy, gives reviewers a versioned plan, and records the decision and execution in MySQL.

## Supported lifecycle operations

| Lifecycle stage | Support |
| --- | --- |
| Joiner | The local seed and setup script provision demo accounts. Employee onboarding requests and automatic joiner provisioning are future work. |
| Mover | HR can propose and apply permanent role changes, including promotions and demotions. Java reconciles the employee's permissions to the full target policy. |
| Leaver | HR can propose offboarding. Apply revokes the employee's assigned permissions and marks the employee inactive. End-to-end offboarding verification is pending. |

HR reviews the Grant, Revoke, and Retain lists before submitting. Two distinct approver accounts must approve, and HR applies the change on or after its effective date. Employees can inspect their own access and see permission indicators across five mock application views. HR and approvers can review request activity and decisions.

## Architecture

```mermaid
flowchart LR
    Browser["React role portals"] -->|Session and CSRF| Java["Spring Boot and Spring Security"]
    Java -->|Delegated planner call| Planner["FastAPI and LangGraph"]
    Planner -->|Directory reads and reviewed submissions| Java
    Planner -.->|Optional form interpretation| Model["Groq or OpenAI"]
    Java -->|Queries and transactional updates| DB[("MySQL")]
    Java -->|SMTP after commit| Gmail["Gmail"]
```

| Component | Technology and responsibility |
| --- | --- |
| Web portal | React, TypeScript, and Vite. Spring Boot serves the packaged frontend. |
| Application backend | Java 21, Spring Boot, Spring Security, and Maven. Owns authentication, authorization, approval, persistence, audit, and Apply. |
| Planner | Python, FastAPI, Pydantic, and LangGraph. Interprets a request, retrieves employee and policy data, compares permission sets, and generates a draft. |
| Persistence | MySQL 8 and InnoDB store employees, login identities, policies, permissions, requests, decisions, and audit events. |
| Notifications | Spring Boot Mail sends through Gmail SMTP with required STARTTLS. |

### Planning and approval

1. HR selects an employee and enters the requested change. Optional natural-language prefill can call a configured model to extract form fields. Typed planning and default API planning are deterministic.
2. Python looks up the employee and target policy through Java, then computes Grant, Revoke, and Retain. A draft can identify missing details or changes that make submission ineligible.
3. HR submits the reviewed draft. Python recomputes it from fresh records, and Java independently revalidates the versions and permission delta before storing the request as `PENDING_APPROVAL`.
4. Two distinct approvers review the snapshot. A rejection closes the request. The second approval moves it to `APPROVED`.
5. HR applies the approved request when its effective date arrives. Java revalidates the plan, updates permissions and the employee record in one transaction, and records `APPLIED` and its audit event.

A committed submission triggers email to both configured approver accounts. The requesting HR operator receives progress and rejection emails. The affected employee receives an access update after Apply. Mail delivery happens after commit and is tracked in application logs. [Architecture and event flow](docs/ARCHITECTURE.md)

### Security

Portal authentication uses sessions, PBKDF2 password hashes, CSRF protection, and role-based authorization. Java uses parameterized queries, a dedicated MySQL service account, row locks, version checks, and request idempotency to enforce the workflow. The planner uses delegated credentials for Java calls. [Controls, evidence, and gaps](docs/SECURITY.md)

## Quick start

1. Install Java 21, Maven, Node.js with npm, Python, and MySQL 8.
2. Clone `https://github.com/malikmk0608/NeuroForge.git` and select a branch containing the portal and Gmail implementation.
3. Create the planner environment and initialize a fresh database or migrate an existing portal database.
4. Build React with `npm --prefix frontend run build` after installing dependencies, then package Java with `mvn -f backend/pom.xml package`.
5. Configure mail if needed. Run `backend/scripts/start-portals.py` with the planner virtual environment's Python. Use `--setup` for first-time account provisioning.
6. Open [the local portal](http://localhost:8081). The launcher also runs the planner on loopback port 8012.

Follow the [installation walkthrough](START_HERE.md) for exact commands, migration, and first-time credentials.

## Repository guide

| Path | Contents |
| --- | --- |
| [frontend/](frontend/) | HR, approver, and employee portals and demo application screens |
| [backend/](backend/) | Spring Boot application, configuration, and launcher |
| [ai-service/](ai-service/) | Planner, standalone mock form, and Python tests |
| [database/](database/) | Schema, seed, and email-column migration |
| [docs/](docs/) | API references, architecture, data model, security, and verification |

- [Java portal, directory, and planner integration API](docs/PORTAL_API.md)
- [FastAPI OpenAPI schema](docs/ai-service.openapi.json) and [local interactive API docs](http://127.0.0.1:8012/docs)
- [Database model and migration](docs/DATABASE.md)
- [Backend operations and mail details](backend/README.md)
- [Groq setup](docs/GROQ_SETUP.md) and [OpenAI setup](docs/MODEL_SETUP.md)

The [original planner handoff](docs/HANDOFF.md), [integration proposal](docs/BACKEND_CONTRACT.md), and [HTTP adapter notes](docs/BACKEND_SETUP.md) retain earlier design and testing context. Use the Java API reference and this branch's setup guide for current portal behavior.

## Verification and limitations

Local integration testing reported successful role-based login, two-step approval, rejection, effective-date checks, role and permission updates, persistence, audit history, and real Gmail messages for each workflow stage. An employee call to the HR directory returned HTTP 403. Java compilation and Python syntax validation passed in that run. Earlier standalone Groq smoke results used synthetic mock records. Integrated live model inference and the full offboarding workflow remain pending. [Testing evidence and pending cases](docs/TESTING.md)

The current build is a local prototype. The approver rule requires distinct accounts with the same approver authority. The mock applications show access indicators, and their backend-level authorization remains unverified. Mail has no automatic retries or persistent delivery record. Temporary access remains draft-only. The role-policy model treats target permissions as the complete entitlement set.

Planned work includes fresh-install testing on teammates' machines, a centralized four-laptop LAN demo, joiner workflows, approval-category enforcement, session invalidation on offboarding, temporary access expiry, richer audit records, notification retry and delivery tracking, and enterprise identity or application integration.
