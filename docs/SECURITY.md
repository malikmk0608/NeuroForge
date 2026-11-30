# Security controls and verification

NeuroForge uses Java as the authority for identity, approval, and access changes. This document describes the controls in the local prototype and the verification evidence available for them.

## Implemented controls

| Control | Implementation |
| --- | --- |
| Session authentication | Spring Security processes portal form login and keeps authentication in the HTTP session. Logout invalidates the session. Fresh employee login requires an active linked record and a stored password hash. |
| PBKDF2 password hashing | Java uses Spring Security's PBKDF2 v5.8 defaults. First-time provisioning uses PBKDF2-HMAC-SHA256 with 310,000 iterations, a random 16-byte salt, and a 32-byte derived key. It sets hashes for accounts missing a password. |
| CSRF | The portal uses `HttpSessionCsrfTokenRepository`. The session endpoint returns a token and React sends `X-CSRF-TOKEN` on mutations, including login and logout. React refreshes the token after authentication changes. |
| Role-based authorization | `ROLE_HR` can plan, submit, and Apply. `ROLE_APPROVER` can decide. Both can read the request queue and detail. `ROLE_EMPLOYEE` can retrieve the signed-in account's own profile. |
| Delegated authorization | The planner receives an in-memory bearer tied to the authenticated HR actor and to the current Java-to-Python request. Its authority permits directory reads, with submission authority granted for a submit call. A separately configured external JWT with `iam.plan` scope is for directory reads. |
| Parameterized queries | Workflow and login SQL bind values with JDBC placeholders. Directory lookups bind parameters through JPA. |
| MySQL privileges | The launcher provisions a local service account with table-specific grants. It can read `app_user`, read role policy and mapping tables, and modify only the workflow and employee tables required by the app. Schema changes and account provisioning use an administrator session. |
| Dual approval | Java requires two distinct approver decisions before Apply. It rejects a decision by the requester, and approval is bound to the reviewed snapshot. |
| Duplicate protection | Java locks the request before checking and recording a decision, with a composite database key enforcing one decision per approver per request. Submission uses a unique requester and UUID pair plus snapshot equality. Reapplying an already applied request returns without another mutation. |
| Transactions and concurrency | Create, decide, and Apply are transactional. Request and employee locks protect workflow changes. Role policy and relevant assignment reads are locked during validation. State and audit records commit together. |
| Effective date and revalidation | Creation rejects dates before the current day in Asia/Kolkata. Apply checks that the date has arrived and revalidates employee activity, role, version, manager eligibility, policy version when applicable, and the permission delta. |
| Secrets | Gmail and optional model credentials come from environment variables. The launcher strips database and Gmail credentials from the Python subprocess environment. User credentials, keys, and actual demo addresses belong in private configuration. |
| Post-commit SMTP | Gmail uses authenticated SMTP with required STARTTLS. A post-commit listener attempts delivery and records success or failure in application logs. |

## Verification evidence

The integration owner reported successful authentication for HR, approvers, and employees. An employee received HTTP 403 from the HR-only directory endpoint. The portal prevented premature Apply and duplicate approval during the reported UI checks. Manual testing also covered effective dates, approval and rejection, permission execution, persistence, audit records, and Gmail notifications. [Test observations and pending cases](TESTING.md)

The source and schema establish the implemented checks above. Direct backend verification for all authorization, CSRF, idempotency, concurrency, and failure scenarios remains pending.

## Remaining limitations

- Both approval categories share the same `APPROVER` authority. Any two eligible distinct accounts with that authority satisfy the current rule.
- Offboarding blocks new login for the inactive linked employee and prevents active profile retrieval. Existing-session invalidation is pending.
- Mock applications display permission indicators. Their own backend-level enterprise enforcement remains unverified.
- The default stack is loopback-only and is intended for local demonstration. Production identity, deployment, and operational security controls remain outside the current verification.
- Gmail failures are logged after commit. Notification retry, durable delivery records, and richer audit metadata remain future work.
- Optional provider interpretation sends user-supplied input and structured details to the configured provider. Use synthetic project data for demo prompts. [Provider setup and verification](../START_HERE.md#optional-groq-prefill)
