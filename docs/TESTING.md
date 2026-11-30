# Testing and verification evidence

The integration owner supplied the local workflow observations below. The documentation review checked the implementation and test artifacts against these observations.

## Reported integrated portal checks

| Check | Expected result | Reported observation |
| --- | --- | --- |
| HR, approver, and employee login | Each account opens its authorized portal. | All three account types authenticated. |
| Submit an access request | A pending request appears with zero approvals. | Submission succeeded and the request entered the approval workflow. |
| Two approvals | Two separate approver accounts advance the request to approved. | Both decisions succeeded and approval progress reached 2/2. |
| Premature Apply | The UI prevents Apply before the required approvals or effective date. | Premature execution was prevented through the UI. |
| Duplicate approval | One approver cannot increase the approval count twice. | The UI prevented a repeat approval. |
| Rejection | A rejected request cannot be applied through the normal workflow. | The rejection path completed as expected. |
| Effective date | An approved request can be applied once its effective date arrives. | Effective-date validation was checked and an eligible request applied successfully. |
| Grant, Revoke, and Retain | Apply adds grants, removes revocations, and preserves retained permissions. | All three operations and the resulting employee role and permissions were verified. |
| Database and audit | Changes and request audit history remain in MySQL. | Access updates and audit history persisted. |
| Employee application screens | Access indicators follow the current employee profile. | Permission indicators and mock views were observed. |
| Employee access to HR-only directory | An authenticated employee receives HTTP 403. | The endpoint returned HTTP 403. |
| Gmail on submission | Both configured approvers receive a request notification. | Real Gmail messages arrived for submission. |
| Gmail on approval or rejection | The requester receives first and second approval updates and a rejection notification on the rejection path. | Real Gmail messages arrived for these decisions. |
| Gmail after Apply | The affected employee receives an access update. | A real Gmail access update arrived. |
| Java compilation and Python syntax | Both checks complete successfully. | Both passed in the integration owner's run. |

## Planner evidence

- FastAPI previously returned a healthy response. OpenAI configuration reported `configured: false`. Successful live inference through the integrated portal is pending.
- The [saved Groq smoke results](live-smoke-results.json) record eight passing synthetic cases using the standalone mock employee backend. They cover model-assisted planning for those examples.
- The [OpenAI setup notes](MODEL_SETUP.md) record an earlier live attempt that returned HTTP 429. The Python client has simulated-response tests for the provider and Java adapter paths.

## Checks rerun during documentation review

The Python suite passed all 68 tests using local fixtures and simulated service responses. Java compiled and packaged offline from cached dependencies. The React production build and standalone JavaScript syntax check passed. The documented planner examples were also exercised against FastAPI with a simulated Java service.

## Reproduce local checks

Use the [setup walkthrough](../START_HERE.md#verify-a-role-change) for the integrated role-change scenario and the [mail verification walkthrough](../backend/README.md#verify-email-notifications) for the inbox sequence. Exercise role and permission changes in a seeded demo database with authorized participants.

With the planner virtual environment active, run the following from `ai-service/`.

```bash
python -m unittest discover -s tests -v
node --check app/static/app.js
```

Run `mvn -f backend/pom.xml compile` from the repository root for a Java compile check. The [standalone directory check](../backend/README.md#local-directory-integration-check) uses a running local MySQL instance and a temporary test issuer.

## Pending verification

The [historical handoff](HANDOFF.md) reports an earlier teammate offboarding check. Complete end-to-end offboarding on the Gmail integration revision is still pending.

- Fresh installs and existing-database migration on teammates' machines.
- Four-laptop LAN integration with one centralized host and database.
- Full offboarding from draft to execution, permission removal, fresh login rejection, and existing-session behavior.
- Live model configuration and inference through the integrated portal.
- Direct backend coverage for premature Apply, duplicate decisions, authorization by role, CSRF, expired credentials, stale snapshots, idempotency conflicts, concurrent decisions and Apply, and transaction rollback.
- Backend-level authorization for the mock enterprise applications.
- SMTP failure handling and response behavior. Automatic retries and persistent delivery tracking remain future implementation work.
