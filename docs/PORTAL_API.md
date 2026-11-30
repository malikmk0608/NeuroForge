# Java REST API

The default base URL is `http://localhost:8081`. React uses relative `/portal` URLs. The packaged application serves both the portal UI and these APIs. [Architecture](ARCHITECTURE.md) · [FastAPI OpenAPI](ai-service.openapi.json)

## Shared request rules

| Route family | Credentials and headers | Common HTTP responses |
| --- | --- | --- |
| Portal GET | Send the session cookie for protected routes. `Accept: application/json` is optional. No CSRF header is required. | `200` JSON, `401` for a missing session on a protected route, `403` when the signed-in account lacks the role. |
| Portal POST | Send the session cookie and `X-CSRF-TOKEN` from `GET /portal/session`. Use `Content-Type: application/json` for JSON bodies. Login uses form encoding. | Missing or stale CSRF returns `403`. A protected request with valid CSRF and no authentication returns `401`. Insufficient authority returns `403`. |
| Delegated `/api` | Send `Authorization: Bearer <delegated-token>`. The chain is stateless. Authorized bearer calls do not require portal CSRF. The token is issued to FastAPI for the duration of a proxied call and is never returned to React. | Invalid or expired delegated credentials return `401`. A recognized caller without sufficient authority receives `403`. |
| External directory `/api` | When `IAM_ISSUER` is configured, send an issuer JWT with audience `neuroforge` and scope `iam.plan`. Session cookies are not credentials for this chain. GETs do not require CSRF. | Invalid or missing JWT returns `401` when JWT authentication is configured. Insufficient scope returns `403`. Without an issuer, this chain supplies no JWT authentication. |

Endpoints have no query parameters. Only the paths marked with braces take path parameters. Routes have no notification side effects unless their descriptions specify an event. JSON examples use seeded demo data or illustrative request IDs, tokens, and timestamps.

## Sessions and accounts

| Method and path | Access | Request | Success and validation |
| --- | --- | --- | --- |
| `GET /portal/session` | Public | No body. Preserve the session cookie for the next request. | `200` with `csrf`. Signed-in sessions also include `username` and `role`. |
| `POST /portal/login` | Public with session CSRF | Form-encoded `username` and `password` with `Content-Type: application/x-www-form-urlencoded`. Example body `username=hr.operations&password=<url-encoded-password>`. | `204`, empty body. Invalid credentials, a missing password hash, or an inactive linked employee yield `401`. Fetch the session again after login for the current cookie, role, and token. |
| `POST /portal/logout` | Session CSRF, no role restriction | No body. | `204`, empty body. Spring Security clears authentication and invalidates the session. Fetch a new session token before signing in again. |
| `GET /portal/directory` | `ROLE_HR` | No body. | `200` with an array of active employees. Same shape as the directory list. See [directory reads](#directory-reads). |
| `GET /portal/profile` | `ROLE_EMPLOYEE` | No body. Identity is derived from the session. | `200` with the linked active employee's profile and requests for that employee. `404` if the linked active profile is unavailable. |

Anonymous and authenticated session responses, respectively:

```json
{"csrf":"<session-token>"}
```

```json
{"csrf":"<session-token>","username":"hr.operations","role":"HR"}
```

Employee profile response example before any requests:

```json
{
  "employee_code": "EF-1005",
  "name": "Ananya Rao",
  "role": "ENGINEER",
  "department": "Engineering",
  "permissions": ["GIT_READ", "GIT_WRITE", "JIRA_EDIT", "VPN_ACCESS"],
  "requests": []
}
```

## Planner proxy

All planner routes require `ROLE_HR`. Java maps each path below to the same suffix under FastAPI's `/agent` route and forwards its HTTP status and JSON body. Portal CSRF applies to each POST. The [Python schema](ai-service.openapi.json) defines the full planner request and response objects.

| Method and path | Body and additional headers | Success and effects |
| --- | --- | --- |
| `GET /portal/planner/form-options` | No body. | `200` with active employees, role names, backend mode, and model configuration. |
| `POST /portal/planner/role-change` | JSON with `employee_code`, `target_role`, and optional `details` and `request_context`. | `200` planning response. A generated draft stays unsubmitted. |
| `POST /portal/planner/offboard` | JSON with `employee_code` and optional `details` and `request_context`. | `200` planning response. A complete offboard draft targets an empty permission set. |
| `POST /portal/planner/plan` | JSON with `message` and optional `details`, `request_context`, and `use_model`. | `200` interpretation and planning response. A configured provider is called only with `use_model: true`. |
| `POST /portal/planner/submit` | JSON `{"plan": <complete reviewed draft>}`. Send `Idempotency-Key` as a UUID, for example `e651c534-2313-48ef-bce6-074815e69849`. | `200` receipt. A new committed request triggers an email attempt for both configured approver accounts. Replaying the same internal creation snapshot and key has no additional submission email. |

### Form options and drafting examples

Form options response excerpt:

```json
{
  "backend_mode": "http",
  "employees": [
    {
      "employee_code": "EF-1005",
      "name": "Ananya Rao",
      "department": "Engineering",
      "role": "ENGINEER",
      "permissions": ["GIT_READ", "GIT_WRITE", "JIRA_EDIT", "VPN_ACCESS"],
      "version": 1
    }
  ],
  "roles": ["ENGINEER", "FINANCE", "HR", "MANAGER"],
  "model": {"provider": "openai", "configured": false}
}
```

Role-change request. For a local workflow test, use today's date in Asia/Kolkata or a future date. The example date illustrates the required format.

```json
{
  "employee_code": "EF-1005",
  "target_role": "MANAGER",
  "details": {
    "effective_date": "2027-01-15",
    "manager": "EF-1002",
    "justification": "Lead the engineering team.",
    "assignment_type": "PERMANENT"
  }
}
```

Offboarding request:

```json
{
  "employee_code": "EF-1005",
  "details": {
    "effective_date": "2027-01-15",
    "manager": "EF-1002",
    "justification": "Employee departure."
  }
}
```

Free-text planning request:

```json
{"message":"Move EF-1005 to MANAGER","use_model":false}
```

A role-change planning response excerpt. With complete details and fresh matching records, the response includes the status and permission fields below. The offboarding equivalent uses `action: "OFFBOARD"`, a null target role, and a Revoke list containing all four current permissions. Free-text planning for the role change produces the same permission lists and asks for any missing details.

```json
{
  "status": "draft_plan_ready",
  "backend_mode": "http",
  "plan": {
    "status": "DRAFT",
    "action": "ROLE_CHANGE",
    "employee_code": "EF-1005",
    "current_role": "ENGINEER",
    "target_role": "MANAGER",
    "expected_employee_version": 1,
    "expected_policy_version": 1,
    "permissions": {
      "grant": ["REPORT_VIEW", "TEAM_DIRECTORY"],
      "revoke": ["GIT_READ", "GIT_WRITE"],
      "retain": ["JIRA_EDIT", "VPN_ACCESS"]
    },
    "required_approvals": 2
  }
}
```

Typed employee codes use the `EF-` prefix followed by four digits. Typed target roles are `ENGINEER`, `MANAGER`, `HR`, and `FINANCE`. The free-text message must contain a non-whitespace character and be at most 4,000 characters. Details support a date, justification up to 1,000 characters, manager employee code, and assignment type. Context is descriptive and supports a title, priority, requester reference, and business unit. Planning outcomes `needs_clarification`, `employee_not_found`, and `policy_not_found` are represented in an HTTP 200 response.

### Submit a reviewed draft

Given the full JSON response saved as `draft.json`, form the exact submission body from its `plan` field. For example, with `jq` installed:

```bash
jq '{plan: .plan}' draft.json > submission.json
```

Send the resulting object as JSON with the UUID header. Python reruns planning from current Java records, checks completeness, changes, versions, and the permission delta, then calls Java with the flattened snapshot. Draft-only temporary assignments are blocked. The receipt below is HTTP 200 here and HTTP 201 on the internal create route.

```json
{
  "request_id": "42",
  "employee_code": "EF-1005",
  "action": "ROLE_CHANGE",
  "status": "PENDING_APPROVAL",
  "required_approvals": 2,
  "approved_count": 0
}
```

Keep the UUID stable for retries of the same submission. The proxy recomputes the draft even on retries, so stale records can stop the request before the Java idempotency lookup. Read current progress from the request detail endpoint.

### Planner errors

- `400` can occur for a missing request body or an invalid UUID supplied to Java. A missing submit UUID reaches FastAPI's required-header validation and returns `422`.
- `422` covers FastAPI field validation, unresolved submission details, and temporary assignment submission. Schema errors have a `detail` array. Planner business errors can include a string `detail` and a `code`.
- `409` covers stale or modified drafts, no changes, missing required versions, or an idempotency conflict.
- Errors from Java directory or creation calls may propagate with the adapter's translated status and body. Adapter failures use `502` for unexpected responses, `503` for connection failure, or `504` for timeout. An unavailable model or a failed Java-to-planner connection can return `503`.

## Request queue, decisions, and Apply

| Method and path | Access | Request | Success, validation, and email |
| --- | --- | --- | --- |
| `GET /portal/requests` | `ROLE_HR` or `ROLE_APPROVER` | No body. | `200` with all request summaries, newest ID first. |
| `GET /portal/requests/{id}` | `ROLE_HR` or `ROLE_APPROVER` | Numeric request ID. No body. | `200` with a summary, reviewed plan, and audit events ordered by audit ID. `404` for a missing record. |
| `POST /portal/requests/{id}/decisions` | `ROLE_APPROVER` | Numeric request ID, CSRF, JSON. Example `{"decision":"APPROVE"}`. | `204`, empty body. Accepts only `APPROVE` or `REJECT` on pending requests, one decision per approver, and rejects a decision by the requester. The second approval sets `APPROVED`. A rejection sets `REJECTED`. Each committed decision triggers an email to the requesting HR account if configured. |
| `POST /portal/requests/{id}/apply` | `ROLE_HR` | Numeric request ID and CSRF. No body. | `204`, empty body. An approved request must reach its effective date in Asia/Kolkata and pass snapshot revalidation. The first successful Apply triggers email to the affected employee's configured account. An already applied request returns `204` without another update or email. |

Invalid numeric path parameters or malformed decision JSON return `400`. Missing records return `404`. State and workflow validation failures return `409`, including duplicate decisions, early Apply, and stale snapshots. For example:

```json
{"detail":"Two distinct approvals are required."}
```

A queue response uses an array of summaries. The same summary shape appears in the employee profile's `requests` array.

```json
[
  {
    "request_id": 42,
    "requester": "hr.operations",
    "employee_code": "EF-1005",
    "name": "Ananya Rao",
    "action": "ROLE_CHANGE",
    "target_role": "MANAGER",
    "status": "PENDING_APPROVAL",
    "effective_date": "2027-01-15",
    "approved_count": 0
  }
]
```

Detail response excerpt, showing its additional fields. `plan` is the flattened Java snapshot described under [internal creation](#internal-request-creation).

```json
{
  "request_id": 42,
  "plan": {
    "action": "ROLE_CHANGE",
    "employee_code": "EF-1005",
    "target_role": "MANAGER"
  },
  "events": [
    {
      "actor": "hr.operations",
      "event_type": "SUBMITTED",
      "occurred_at": "2027-01-14T10:30:00.000+00:00"
    }
  ]
}
```

## Directory reads

All four `/api` GET routes accept a valid delegated directory or submit token, or an external JWT with the directory scope when enabled. They take no body and do not send notifications.

| Method and path | Purpose and validation | Success |
| --- | --- | --- |
| `GET /api/employees` | List active employees ordered by employee code. | `200` array of employee objects. |
| `GET /api/employees/{code}` | Match a single active employee by code. Unknown or inactive records return `404`. | `200` employee object. |
| `GET /api/roles` | List role policies ordered by role. | `200` array of policy objects. |
| `GET /api/roles/{role}/permissions` | Match a role-policy row. An unknown role returns `404`. | `200` policy object, including permissions and version. |

An employee object and a role-policy object follow. List routes wrap their respective objects in arrays.

```json
{
  "employee_code": "EF-1005",
  "name": "Ananya Rao",
  "department": "Engineering",
  "role": "ENGINEER",
  "permissions": ["GIT_READ", "GIT_WRITE", "JIRA_EDIT", "VPN_ACCESS"],
  "version": 1
}
```

```json
{
  "role": "MANAGER",
  "permissions": ["JIRA_EDIT", "REPORT_VIEW", "TEAM_DIRECTORY", "VPN_ACCESS"],
  "version": 1
}
```

## Internal request creation

`POST /api/access-requests` is the FastAPI callback. It requires a Java-issued delegated bearer with `SUBMIT_REVIEWED_PLAN`, `Content-Type: application/json`, and an `Idempotency-Key` UUID. The authenticated username must still be an HR account. There are no path parameters. External directory JWTs grant directory reads only.

Example of the flattened body Java receives:

```json
{
  "action": "ROLE_CHANGE",
  "employee_code": "EF-1005",
  "current_role": "ENGINEER",
  "target_role": "MANAGER",
  "expected_employee_version": 1,
  "expected_policy_version": 1,
  "effective_date": "2027-01-15",
  "manager": "EF-1002",
  "justification": "Lead the engineering team.",
  "assignment_type": "PERMANENT",
  "proposed_permissions": {
    "grant": ["REPORT_VIEW", "TEAM_DIRECTORY"],
    "revoke": ["GIT_READ", "GIT_WRITE"],
    "retain": ["JIRA_EDIT", "VPN_ACCESS"]
  }
}
```

Offboarding uses `action: "OFFBOARD"`, a null `target_role` and `assignment_type`, and omits `expected_policy_version`. Its permission delta revokes all current permissions. Python can include `request_context` when the draft contains non-default context. Java takes the requester from the delegated identity.

Java checks the active employee and current role, employee version, target policy version when applicable, eligible active reporting manager, justification, effective date, supported action, and the sorted permission delta. Role changes must be permanent and change the role or permissions. A successful creation returns `201` and the [submission receipt](#submit-a-reviewed-draft). An identical creation replay returns the original receipt with `201`. Java commits the request and submission audit record before attempting notifications to the two configured approvers. A replay does not send another submission email.

A missing or malformed UUID, malformed body, or unparseable effective date can produce `400`. Unknown records can produce `404`. A past date, stale or conflicting plan, or reuse of a key with a different snapshot returns `409`. Java workflow errors from the portal controller use a JSON object with `detail`. Security filter errors can have an empty body.
