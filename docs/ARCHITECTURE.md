# Architecture

Spring Boot serves the React build and exposes role-specific workflows. FastAPI runs the planner, and MySQL is the authoritative store for access and approval state. Gmail SMTP is an outbound notification channel.

```mermaid
flowchart LR
    subgraph Client["Browser"]
        React["React and Vite build"]
    end
    subgraph Host["Local application host"]
        Web["Spring Security and portal controllers"]
        Bridge["PlannerBridge"]
        Flow["AccessWorkflow and directory repository"]
        Planner["FastAPI and LangGraph"]
        DB[("MySQL / InnoDB")]
        Notify["Post-commit listener and mail sender"]
    end
    React -->|Session cookie and CSRF token| Web
    Web --> Bridge
    Web --> Flow
    Bridge -->|HTTP and delegated caller token| Planner
    Planner -->|Bearer-protected directory and submission APIs| Web
    Flow --> DB
    Flow -->|Committed notification event| Notify
    Notify -->|SMTP with STARTTLS| Gmail["Gmail"]
    Planner -.->|Explicit interpretation request| Provider["Configured model provider"]
```

## Component responsibilities

| Component | Responsibility |
| --- | --- |
| React | HR request and progress screens, approver queue, and employee profile and mock applications. The employee views refresh against the signed-in profile. |
| Spring Security | Session and PBKDF2 login, CSRF protection for portal mutations, role checks, and separate stateless security for internal directory and submission APIs. |
| PlannerBridge | Converts an authenticated HR portal action into a scoped planner call and forwards the response status and JSON. |
| FastAPI and LangGraph | Interpret typed or text input, retrieve the employee and policy, compute permission differences, validate details, and return a draft. Submission recomputes the draft before asking Java to create a request. |
| AccessWorkflow | Validates the actor and proposed changes, manages transitions and audit, and applies approved permission changes. |
| MySQL | Stores employee data, login identities, policies, assignments, reviewed snapshots, approvals, and audit evidence. |
| Notification listener and sender | Consume in-process events after commit and send synchronous email through Gmail SMTP. |

## Planning and submission

```mermaid
sequenceDiagram
    actor HR
    participant J as Spring Boot
    participant P as FastAPI planner
    participant D as MySQL
    participant G as Gmail SMTP

    HR->>J: Generate a plan
    J->>P: Forward request with a delegated bearer
    P->>J: Read current employee and relevant policies
    J->>D: Read versioned access data
    D-->>J: Employee and policy data
    J-->>P: Versioned directory records
    P-->>J: Draft with Grant, Revoke, and Retain
    J-->>HR: Show draft for review
    HR->>J: Submit reviewed plan with a UUID key
    J->>P: Forward submission with submit authority
    P->>J: Reload directory records
    P->>P: Recompute and compare the reviewed plan
    P->>J: POST /api/access-requests
    J->>D: Validate, persist snapshot and audit, then commit
    J->>G: Attempt submission mail for both configured approvers
    J-->>P: 201 creation receipt
    P-->>J: 200 submission receipt
    J-->>HR: Show request ID and approval progress
```

Form options and drafts do not create approval records. The planner's optional provider call only interprets the supplied text and request fields. Python computes permission differences from Java data. The integrated browser flow uses the Java proxy. The standalone Python mock form is a separate development entry point.

## Review and Apply

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: Reviewed plan submitted
    PENDING_APPROVAL --> PENDING_APPROVAL: First distinct approval
    PENDING_APPROVAL --> APPROVED: Second distinct approval
    PENDING_APPROVAL --> REJECTED: Rejection
    APPROVED --> APPLIED: HR applies on or after effective date
    REJECTED --> [*]
    APPLIED --> [*]
```

```mermaid
sequenceDiagram
    actor A as First approver
    actor B as Second approver
    actor H as HR
    participant J as Spring Boot
    participant D as MySQL
    participant G as Gmail SMTP
    actor E as Employee

    A->>J: Approve reviewed request
    J->>D: Lock request, record decision and audit, then commit
    J->>G: Attempt first approval email to HR
    B->>J: Approve reviewed request
    J->>D: Lock request, record decision and APPROVED, then commit
    J->>G: Attempt completed approval email to HR
    H->>J: Apply after the effective date arrives
    J->>D: Lock request, revalidate, update access and audit, then commit
    J->>G: Attempt access update email to employee
    E->>J: Refresh own employee profile
    J-->>E: Current permissions for an active employee
```

A rejection commits its decision and audit event, changes the state to `REJECTED`, and triggers a rejection email to HR. Offboarding marks the employee inactive, which excludes the employee from future login lookups and active profile retrieval. Invalidation of existing sessions is pending.

## Trust and transaction boundaries

- The browser submits form data and descriptive request context. Spring Security supplies the authenticated actor from the session. The frontend's permission indicators are presentation logic.
- Java creates a random, in-memory delegated bearer for each proxied request. The entry is removed when the call finishes. Python forwards that bearer to Java and receives either directory access or directory access plus submission, depending on the call.
- The planner receives no direct database or SMTP credentials from the launcher. Model keys are server-side. When optional interpretation is requested, the configured provider receives the supplied message and request fields.
- Java validates snapshots against current employee and role-policy data. Create, decide, and Apply use transactions and row locks at their respective consistency boundaries. Request state and audit writes commit together. Apply also updates employee permissions and the employee row in the same transaction.
- The workflow publishes events during the transaction. `NotificationListener` runs at `AFTER_COMMIT` and synchronously attempts Gmail SMTP. A rollback prevents that listener from sending. A mail failure is logged after the database commit. Application logs do not provide per-recipient delivery tracking.

See [Java API](PORTAL_API.md), [database tables and locking](DATABASE.md), and [security controls](SECURITY.md).

## Planned four-laptop demonstration

The HR laptop is planned to host the backend, planner, and a single MySQL database. The department approver, security approver, and employee laptops would use browsers on the same trusted LAN and connect to that host. The backend and planner bind to loopback by default. Network setup and end-to-end validation for this configuration are pending.
