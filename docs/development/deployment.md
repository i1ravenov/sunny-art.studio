# Deployment

**Status:** Skeleton from Phase 0. Nothing is deployed, and no AWS resources exist for this project.

The target topology is in [ADR-012](../architecture/decisions/ADR-012-aws-deployment-topology.md) (still *Proposed*, decision D-14) and [implementation-plan.md §9](../architecture/implementation-plan.md#9-aws-infrastructure-implementation-plan).

## Rules

- No paid AWS resource is created, and nothing is deployed or destroyed, without explicit approval (CLAUDE.md §13).
- Before the first deployment, an itemized cost estimate is presented for approval (Phase 8).
- Secrets live in AWS Secrets Manager, never in the repository.

## To be written in Phase 8

- Account and region setup (`eu-central-1`; the CloudFront certificate in `us-east-1`).
- CDK bootstrap and the GitHub OIDC deploy role.
- Deploying through CI with a manual approval step.
- Post-deploy checks, including the SSRF check against the real metadata endpoints (SEC-09b).
- Teardown procedure (only with approval).
