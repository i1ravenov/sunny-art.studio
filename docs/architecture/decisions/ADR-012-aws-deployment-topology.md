# ADR-012: AWS deployment topology and cost posture

- **Status:** **Proposed.** On 2026-12-18 you asked for stronger SSRF and IAM requirements, especially for ECS task credentials and metadata endpoints; they are in "Credential and metadata protection" below. The region follows your D-09 input.
- **Date:** 2026-12-18 (revised in the self-review the same day: CloudFront VPC origin, NACL limits, scale-in protection)
- **Decision IDs:** D-14
- **Related:** ADR-002, ADR-007; plan §9

## Context

The specification targets ECS Fargate, RDS PostgreSQL with pgvector, S3, SQS, Bedrock, CloudWatch, Secrets Manager and CDK (§20.3). It calls for cost-conscious infrastructure: budgets, tagging, no unnecessary always-on resources, and separate dev and prod environments (§19.3). CLAUDE.md §13 forbids creating paid resources without explicit approval.

## Problem

Pick a topology that is secure, supports long-running workers and SSE, and doesn't carry large fixed costs while the product is unvalidated.

## Considered alternatives

| Area | Options |
|---|---|
| Worker compute | **ECS Fargate (scale on queue depth, minimum 0 in dev)** · Lambda (15-minute cap; long runs would need Step Functions) · EC2 (operational overhead) |
| Dev egress | **Public subnets with public IPs and locked-down security groups and NACLs (no NAT)** · NAT Gateway (large fixed cost) · NAT instance (cheaper, self-managed) · VPC interface endpoints (per-AZ hourly cost; no general internet egress for web fetching) |
| Database | **RDS PostgreSQL 17 `t4g`, single-AZ in dev, stoppable** · Aurora Serverless v2 with scale to zero (resume delay; deviates from "RDS PostgreSQL") |
| Frontend and API edge | **CloudFront + S3 (OAC) for the SPA, `/api/*` to an internal ALB through a CloudFront VPC origin, same origin** · an internet-facing ALB restricted to the CloudFront prefix list plus a shared-secret header (works, but the ALB stays publicly addressable and the secret must be rotated) · a separate API domain (cross-origin cookies, CORS) |
| Accounts | **Separate dev and prod accounts (AWS Organizations)** · one account with prefixes |

## Decision

- **Region:** `eu-central-1` (Frankfurt), following D-09. The CloudFront certificate is issued in `us-east-1`, as CloudFront requires.
- **Network:** a VPC across 2 AZs.
  - Public subnets for Fargate tasks in dev, with **dedicated subnets for the worker**.
  - Private subnets with no internet route for the internal ALB and RDS.
  - An S3 gateway endpoint (no hourly cost).
  - Backend security group: inbound only from the ALB. Worker security group: no inbound at all.
  - Worker subnet NACL: deny egress to the VPC CIDR except RDS on 5432. This stops an SSRF bug from reaching other services inside the VPC.
  - **Limit of this control:** NACLs and security groups do not filter traffic to Amazon DNS or to the instance-metadata and ECS task-metadata endpoints (`169.254.169.254`, `169.254.170.2`). The application-level SSRF guard (plan SEC-09) is the only protection for those, and its tests treat them as must-block addresses.
- **Compute:** an ECS cluster with two Fargate services (`backend`, `ai-worker`) from images in ECR. The worker scales out on queue depth (minimum 0 in dev) and holds ECS task scale-in protection while it holds a job lease, because its messages leave the queue once work starts (ADR-002). Graceful shutdown with `stopTimeout` 120 s (the Fargate maximum).
- **Edge:** CloudFront serves the SPA from S3 through Origin Access Control and routes `/api/*` to an **internal** ALB through a **VPC origin**. The ALB's security group allows only the CloudFront managed prefix list. Caching is disabled for `/api/*`. SSE has heartbeats under the idle timeouts. An ACM certificate (us-east-1) for `sunny-art.studio`.
- **Data:** RDS PostgreSQL 17 (pgvector 0.8.0 is available on RDS from 17.1), encrypted, automated backups, an RDS-managed master secret, and service role credentials in Secrets Manager. S3 buckets are private, encrypted, with Block Public Access and lifecycle rules, and keys prefixed by project id. SQS queues and DLQs are encrypted.
- **Accounts:** separate dev and prod accounts. CI deploys through a GitHub OIDC role per environment, with manual approval.
- **Cost controls:** AWS Budgets alerts at 50/80/100%; mandatory tags; the dev backend can scale to 0 and RDS can be stopped; per-user and per-execution LLM caps in the application.
- **Production networking** (NAT Gateway, NAT instance or private subnets with endpoints) is decided before Phase 9 with a cost estimate.
- **Nothing is deployed** until you approve an itemized cost estimate (plan Phase 8).

## Credential and metadata protection

The worker fetches attacker-influenced URLs and parses untrusted files, so it is the component most likely to be abused to reach the ECS task-credentials endpoint (`169.254.170.2`) or other metadata services. NACLs and security groups cannot filter that traffic. The controls are therefore layered in the application, the task and IAM (plan §11):

| Layer | Requirement | Plan ID |
|---|---|---|
| Outbound requests | Connect only to globally routable addresses, with an explicit deny list that includes all of `169.254.0.0/16`, `fe80::/10` and `fd00:ec2::/32`. Canonical host forms only, DNS pinning, every redirect re-checked, environment proxies ignored | SEC-09, SEC-09a |
| Tests | Every metadata address in every encoding, resolving hostnames, redirect chains and DNS rebinding; from Phase 8, a post-deploy check from inside the worker task against the real endpoints | SEC-09b |
| Parsing | HTML and PDF extraction runs in a child process with an allowlisted environment (no `AWS_*`, no `ECS_CONTAINER_METADATA_URI*`, no database or API secrets). The parent is non-dumpable, so the child cannot read the parent's environment or memory. The credentials endpoint answers only on a per-task path published through those variables | SEC-25 |
| IAM | Explicit actions on explicit ARNs, permissions boundaries on both task roles, a separate task execution role, Bedrock limited to the approved inference-profile and model ARNs | SEC-18 |
| Blast radius | `documents` and `artifacts` buckets accept requests only through the VPC's S3 gateway endpoint, so stolen credentials can't read project data from outside. SQS, Bedrock and Secrets Manager can't be tied to the VPC without paid interface endpoints: accepted for dev, decided with a cost estimate before production | SEC-26 |
| Container | Non-root, read-only root filesystem, no added capabilities (no `SYS_PTRACE`), ECS Exec off in production | SEC-27 |
| Detection | CloudTrail with an alarm on task-role calls outside the expected set; GuardDuty optional (paid) | SEC-28 |
| Escalation | If the Phase 9 threat model finds the residual risk too high: move fetching and parsing into a separate service with no IAM role (new ADR) | SEC-29 |

Fargate does not give tasks the EC2 instance metadata service; this is verified in Phase 8, and the guard blocks the address regardless.

## How it works

Fargate tasks with public IPs and no inbound security group rules can't be reached from the internet, yet can call AWS APIs and fetch web pages without a NAT Gateway, which is typically one of the largest fixed costs in a small VPC. A CloudFront VPC origin lets CloudFront reach a load balancer that has no public address at all, so the API is reachable only through CloudFront on the same origin as the SPA. That keeps cookies and SSE simple and puts TLS and caching at the edge.

## Consequences and trade-offs

- Tasks in public subnets rely on correct security group and NACL rules. These are verified by CDK assertion tests and cdk-nag.
- Each task in a public subnet has a public IPv4 address, which AWS bills hourly. This is small compared with a NAT Gateway but appears in the cost estimate.
- RDS single-AZ in dev means no automatic failover there, which is acceptable for dev.
- A stopped RDS instance restarts automatically after 7 days. A scheduled stop, or accepting that cost, is needed.
- VPC origins are a newer CloudFront feature. Their behavior with long-lived SSE connections is verified in Phase 8; the fallback is the internet-facing ALB with prefix list and secret header.

## Revisit when

The product moves to production traffic, compliance requirements appear, or measured costs differ from the estimate.
