# Sunny Art — Security Requirements

**Status:** Architecture baseline from Phase 0. Implemented in Phase 1, with tests: SEC-01 (session cookie and CSRF), SEC-02 (owner-scoped queries, authorization matrix), SEC-03 (dev-login startup guard) and SEC-05 (database grants); SEC-23 in part (lock files, `pip-audit`, `npm audit`, Dependabot). Everything else is not implemented yet.
**Depends on decisions:** D-07, D-11 (approved). The network, IAM and credential-protection requirements belong to D-14 (open; strengthened on your request). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §11 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 11. Security requirements

| ID | Requirement | Verification |
|---|---|---|
| **Identity and access** | | |
| SEC-01 | Every API request except health is authenticated. Sessions are HttpOnly, Secure, SameSite=Lax cookies; CSRF tokens are required for state-changing requests. | Security slice tests |
| SEC-02 | Authorization happens on the server for every resource through owner-scoped queries; another user's resources return 404. Frontend checks are cosmetic only. | Endpoint authorization matrix test (§10.4) |
| SEC-03 | Dev authentication exists only in the `local` profile. Startup fails if it is combined with `aws`. | Startup guard test |
| **Data isolation** | | |
| SEC-04 | Every retrieval and vector query takes `project_id` as a required parameter and filters by it. | Retriever isolation integration tests |
| SEC-05 | Database roles enforce schema ownership. The AI role cannot read `app` tables except the worker views. | Migration test that asserts grants |
| **Uploads and files** | | |
| SEC-06 | Allowlist PDF and UTF-8 text, check magic bytes, size cap (default 25 MB), sanitize filenames, store under random keys. Original filenames are never used as paths. | Upload tests |
| SEC-07 | Parsing runs in a subprocess with time, memory and page limits. A parser crash fails the document, never the worker. | Ingestion sandbox tests |
| SEC-08 | S3 buckets are private, encrypted and have Block Public Access. Downloads go through authorized backend endpoints or short-lived presigned URLs issued after authorization. | CDK assertions, API tests |
| **External content and SSRF** | | |
| SEC-09 | **Outbound allowlist, not a blocklist.** The fetcher connects only if *every* address the hostname resolves to is globally routable (Python `ipaddress` `is_global`), and additionally never to an explicit deny list that is checked even if a library's definition changes: `169.254.0.0/16` and `fe80::/10` (link-local, which includes instance metadata `169.254.169.254`, ECS task metadata and credentials `169.254.170.2`, Amazon DNS `169.254.169.253` and time sync `169.254.169.123`), `fd00:ec2::/32` (AWS IPv6 metadata and DNS), the VPC CIDR, `100.64.0.0/10`, loopback, RFC 1918, `fc00::/7`, `0.0.0.0/8`, multicast and reserved ranges. IPv4-mapped, NAT64 (`64:ff9b::/96`) and 6to4 addresses are reduced to their embedded IPv4 address before the check. | SSRF test table |
| SEC-09a | **Request rules.** Only `http` and `https`, only ports 80 and 443, no user info in URLs (`user:pass@host`), hostnames IDNA-normalized, numeric hosts accepted only in canonical dotted or bracketed form (decimal, octal and hex forms such as `2852039166` or `0xA9FEA9FE` are rejected). DNS is resolved by the fetcher, and the connection is **pinned to the vetted IP**, with TLS SNI and certificate verification against the original hostname. Every redirect is re-validated (at most 5). Proxy settings from the environment are ignored (`trust_env=False`). | SSRF test table |
| SEC-09b | **SSRF test matrix.** Every deny-list range, plus each metadata address in every encoding (decimal, octal, hex, IPv4-mapped IPv6, NAT64, `fd00:ec2::254`), hostnames that resolve to them, redirect chains that end at them, and DNS rebinding (a resolver that returns a public address and then a private one). From Phase 8, a post-deploy check runs the fetcher inside the worker task against the real metadata endpoints and must be blocked. | CI tests; post-deploy check |
| SEC-10 | Response limits: 10 MB, 20 s total timeout, content-type allowlist, decompression-bomb protection (cap on decompressed size). | Fetcher tests |
| SEC-11 | Honor robots.txt with a generic User-Agent (no personal data). No paywall circumvention, no logins. | Robots tests |
| SEC-12 | Network defense in depth: the worker subnets deny egress to internal VPC ranges except the database. This does **not** cover the metadata and task-credential endpoints, which NACLs cannot filter, so SEC-09 and SEC-25 are the controls for those. | CDK assertions |
| SEC-25 | **Untrusted content is parsed without access to credentials.** HTML and PDF extraction (web pages and uploads) runs in a child process with resource limits and an **allowlisted environment**: no `AWS_*` variables (in particular not `AWS_CONTAINER_CREDENTIALS_RELATIVE_URI` or `…_FULL_URI`), no `ECS_CONTAINER_METADATA_URI*`, no database DSN, no API keys. The parent worker marks itself non-dumpable (`prctl(PR_SET_DUMPABLE, 0)`), so a child running as the same user cannot read the parent's `/proc/<pid>/environ` or memory. The ECS credentials endpoint only answers on a per-task path that is published through those variables, so a compromised parser has no way to find it. | Sandbox tests: the child sees none of the variables and cannot read the parent's environment |
| **LLM and prompt injection** | | |
| SEC-13 | Retrieved content is data: delimited, escaped, labeled untrusted. Nodes that process content have no tools. | Prompt review, injection fixtures |
| SEC-14 | All model outputs are schema-validated. Models never produce URLs or reference metadata; IDs are resolved against the database. | Validator tests |
| SEC-15 | No shell or code execution derived from model or content output (CLAUDE.md §11). | Code review checklist; no subprocess calls outside the parsing sandbox (SEC-25) |
| SEC-16 | Report rendering is inert: structured components, no raw HTML. | XSS tests |
| **Secrets and IAM** | | |
| SEC-17 | No secrets in the repository. `.env` is git-ignored and `.env.example` holds placeholders. Deployed secrets live in Secrets Manager. | CI secret scanning |
| SEC-18 | Least-privilege task roles (§9.4): explicit actions on explicit resource ARNs, no wildcards except where an AWS API requires them, no IAM, STS, KMS-admin, ECS or EC2 control-plane actions. Both task roles carry a **permissions boundary** that caps them even if a later change widens a policy. The task *execution* role (image pull, log delivery, secret injection) is separate from the task role the code uses. Bedrock access is restricted to the approved inference-profile and foundation-model ARNs. | CDK assertions, cdk-nag, IAM policy unit tests |
| SEC-26 | **Stolen credentials are worth little outside the VPC.** The `documents` and `artifacts` bucket policies deny any request that does not arrive through the VPC's S3 gateway endpoint (`aws:SourceVpce`), with an explicit exception only for the deploy and break-glass admin roles. SQS, Bedrock and Secrets Manager cannot be tied to the VPC without paid interface endpoints; that residual risk is accepted for dev and decided, with a cost estimate, before production (D-14). Task role credentials are short-lived (rotated by ECS). | CDK assertions; post-deploy check that S3 access from outside the VPC is denied |
| SEC-27 | **Container hardening.** Non-root user, read-only root filesystem with a small `tmpfs` for scratch space, no added Linux capabilities (in particular not `SYS_PTRACE`), no privileged mode. ECS Exec is off in production and enabled in dev only temporarily, with your approval. | CDK assertions |
| SEC-28 | **Detection.** CloudTrail management events are recorded (the first trail is free). An alarm fires when a task role calls an API outside its expected set (for example any `iam:*`, `sts:*` or `secretsmanager:*` call on another secret). Amazon GuardDuty is optional and paid; it is proposed with a cost estimate before production. | Alarm test in Phase 8 |
| SEC-29 | **Escalation path.** If the Phase 9 threat model or a penetration test finds the residual risk too high, fetching and parsing move into a separate service whose task has **no IAM role at all**. That would be a new deployable and needs its own ADR. | Phase 9 threat model |
| **Data protection** | | |
| SEC-19 | Encryption in transit (TLS at CloudFront and ALB; TLS to RDS) and at rest (RDS, S3, SQS). | CDK assertions |
| SEC-20 | Deletion: project deletion removes database rows and S3 objects (asynchronously); checkpoints are purged 7 days after a terminal state; Langfuse retention is configured if enabled. | Deletion integration tests |
| SEC-21 | Logs carry IDs, not content: no prompts, document text, cookies or tokens in application logs. | Log review, logging tests |
| **Abuse and cost** | | |
| SEC-22 | Per-execution budgets, per-user concurrency limits, per-user daily cost caps, and API rate limiting on mutating endpoints. | Limit tests |
| **Supply chain** | | |
| SEC-23 | Pinned dependencies (lock files), Dependabot, `pip-audit` / `npm audit` / Maven dependency checks, container image scanning, non-root containers with a read-only root filesystem where feasible. | CI security job |
| SEC-24 | Progress events and error messages are sanitized: no internal prompts, stack traces or secrets (spec §13.3). | Event mapping tests |

**Note on Bedrock data handling.** This design relies on AWS's documented position that Bedrock does not use prompts or completions to train models. Confirm the current terms during Phase 3.
