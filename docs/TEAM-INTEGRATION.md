# Shared team demo and provisioning roadmap

## First milestone: one request across four laptops

Use one team host for the signed-in React portal, Spring Boot, the HTTP-mode planner and the seeded MySQL database. Each teammate signs into that portal with a different NeuroForge account. Individual clones and disposable databases are still useful for development.

1. Pick one host and a database owner. For the first demo, use the laptop that already contains the seeded database. For continuous availability use a team-managed staging host. Back up the selected database before schema migrations. Seed once on a fresh installation.
2. Start the existing portal on the host using [the launcher instructions](../START_HERE.md#run-the-three-login-portals). Verify login at `http://localhost:8081`. MySQL uses port 3306 and the planner uses 8012 on the host. Teammates need only browser access to the portal.
3. Give the team one reachable HTTPS URL. One option for a laptop demo is Tailscale Serve. Put the four devices in a team-controlled tailnet with HTTPS enabled and allow the teammates to reach the host on port 443. Have the host owner run the following in a second terminal on a machine with Tailscale installed and an available Serve endpoint. [Tailscale Serve guide](https://tailscale.com/kb/1312/serve)

   ```powershell
   tailscale serve http://127.0.0.1:8081
   ```

   Share the printed HTTPS URL with the team. Leave the launcher and foreground Serve process running during the demo. Ctrl+C in the Serve terminal ends that forwarding session. Keep MySQL and the planner private to the host. For a shared deployment, the Gmail integration should build links using the shared portal URL.
4. Give each person their assigned portal identity from the shared installation. Use separate credentials for HR, the two approvers and the employee. One submission should appear with the same request number in both approver queues. Verify 0/2, 1/2 and 2/2 on the same request. HR applies, then the employee sees the change on their own laptop. Record this separately from earlier tests on one computer.

### Team demo progress

Nikhitha tested the shared ngrok URL on the host laptop. Both approvers approved request #4 for Diya Menon (EF-1007). The employee portal still showed ENGINEER at 2/2 and showed the role change after HR applied it. The remaining sharing check is to have a teammate sign in from a second laptop and view the same request number. This can run independently of connector development.

## First connector milestone

Implemented on nikki as an opt-in fixture preview. The [walkthrough and isolated test](../START_HERE.md#try-the-github-membership-preview-on-nikki) use Ananya (EF-1005) and the engineering-readers team. The separate [live pilot](../START_HERE.md#pilot-real-github-team-provisioning) queues reviewed operations and verifies GitHub membership before completing Apply.

For the GitHub pilot, the unit of approval is one employee's membership in one team in a test organization. Spring Boot should resolve the employee and team from explicit mappings when preparing the plan. Show the approver the GitHub account, organization, team and whether membership will be granted or removed.

Freeze the operation in the reviewed request snapshot before either approval. Associate it with the request ID on submission. Store the employee code, provider connection ID, provider account ID, team ID, desired membership and mapping version alongside the existing employee and applicable policy versions. Display names help reviewers recognize the targets. Stable IDs identify them during execution. If a required identity or team mapping is missing, identify it during planning. If a mapping changes after review, require a fresh plan.

The first backend test can use fixture IDs for a test account and team. Prepare a role change, inspect the same operation as both approvers, and verify that changing the account or team requires fresh approval. The worker regression also covers pending invitations and uncertain writes using a loopback GitHub simulator.

## Provisioning milestones

| Order | Deliverable | Evidence to collect |
| --- | --- | --- |
| 1 | Define an immutable approved operation with application, external employee ID, target group/resource, desired membership, policy version and request ID. Resolve external identities explicitly. | A reviewer can see exactly which external account and resource will change. |
| 2 | Extend Spring Boot Apply to enqueue those operations in MySQL in the same transaction as the request-state change. Use a uniqueness constraint per approved operation. Keep the existing local-only flow for plans without external targets. | Duplicate Apply or a server restart produces one durable job per operation. The remote request remains in progress until verification completes. |
| 3 | Add a worker, connector registry and a test connector. Store attempt and verification results by operation. Claim work atomically, retry transient errors with backoff, and reconcile uncertain outcomes by reading provider state before replaying writes. | Simulate provider A succeeding and B timing out, including a crash after an external write. After restart, only unresolved work needs attention. |
| 4 | Pilot GitHub team membership in an authorized test organization. Use a test team and a known test member. Verify a grant and a revoke through the supported membership API. | Read back the actual membership before marking an operation verified. Record pending invitations separately. [GitHub team members API](https://docs.github.com/en/rest/teams/members) |
| 5 | Add an integration status page and per-request execution history. Define who may administer connections. Keep provider secrets server-side and explicitly limit which environment variables the planner inherits. | Approvers see reviewed operations. Operators can see verified, pending and failed operations, with credentials redacted. |
| 6 | Verify the [Jira Cloud pilot](../START_HERE.md#pilot-jira-cloud-group-provisioning) in an authorized sandbox, then add GitLab, Google Workspace, Microsoft Entra ID, AWS IAM Identity Center and Slack individually. Confirm the team's sandbox, API entitlement, least-privilege scopes, mapping and verification method for each. | Each connector passes its own grant, revoke, repeated execution and failure tests against an authorized sandbox. |
| 7 | Extend lifecycle workflows to Joiner, Mover and Leaver. Define how onboarding links newly created external identities and how offboarding handles partial revocation. | Demonstrate onboarding, a role change and offboarding with provider-side evidence and an audit trail. |

Local-only Apply still commits IAM changes and records APPLIED in one MySQL transaction. For an external request, the worker verifies each provider operation before that transaction. The pilot supports manual retry and keeps verified progress. Automatic backoff and cancellation remain future work. Keep human approvals in Spring Boot, provider credentials in the worker and planning in Python.
