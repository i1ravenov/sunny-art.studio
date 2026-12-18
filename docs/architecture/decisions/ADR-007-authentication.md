# ADR-007: Authentication and session model

- **Status:** **Accepted** (2026-12-18), approved as D-07
- **Date:** 2026-12-18
- **Decision IDs:** D-07
- **Related:** ADR-012; plan §5.4, §11 (SEC-01 to SEC-03)

## Context

The specification requires user-level access control and data isolation (§14.1), but schedules authentication for Phase 9 and lists Amazon Cognito only as a "future addition" (§12). (Spec 1.1 now reflects this decision in §12 and §14.1.) Progress is delivered through SSE (§13.3). Enterprise multi-tenancy is out of scope.

## Problem

1. Isolation must be built and tested from the first data-bearing endpoint, not retrofitted.
2. Browser `EventSource` cannot attach an `Authorization` header, so bearer-token SPAs need workarounds for SSE.
3. We want to avoid storing passwords and building reset, lockout and email flows.

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. **BFF: Spring Security session cookie (HttpOnly, SameSite=Lax) + CSRF; Cognito as IdP via `oauth2Login`; dev form login locally** | Tokens never reach JavaScript; `EventSource` works natively; no password storage | Server-side sessions, stored in PostgreSQL with Spring Session JDBC; Cognito becomes an MVP dependency |
| B. SPA with OIDC PKCE + bearer JWT; backend as resource server | Stateless backend; common pattern | SSE needs fetch-streaming or query-string tokens; tokens in browser memory are exposed to XSS |
| C. Own accounts (email + password hash) | No external dependency | Password storage, reset, verification and lockout are all ours to build and secure |
| D. Social login only (Google OIDC) | Simple for users | Vendor lock-in for identity; can be added later as a federated provider in Cognito |

## Decision

Adopt **A**:

- **Local (`local` profile):** Spring Security form login against seeded dev users. The beans exist only in this profile, and startup **fails** if `local` auth is combined with the `aws` profile.
- **AWS (`aws` profile):** a Cognito user pool with Hosted UI, the backend as a confidential OIDC client (`oauth2Login`), and just-in-time provisioning of `app_user` keyed by the `sub` claim.
- **Sessions:** an HttpOnly, Secure, SameSite=Lax cookie on the same origin (CloudFront routes `/api/*` to the backend). CSRF tokens on state-changing requests. Short idle timeout. On AWS, sessions are stored with **Spring Session JDBC** in the existing PostgreSQL from the start, so deployments and task restarts don't log users out.
- **Authorization:** in the service layer, through owner-scoped queries. A resource that is not found *or not owned* returns 404. A parameterized authorization-matrix test covers every endpoint.
- **Phase 1** ships the local login and owner scoping. **Phase 8** adds Cognito.

## How it works

In a backend-for-frontend setup, the backend completes the OIDC flow and keeps the tokens server-side, while the browser holds only an opaque session cookie. Because the SPA and API share an origin, cookies, including those on `EventSource` requests, are sent automatically. SameSite plus CSRF tokens protect against cross-site requests.

## Consequences and trade-offs

- Cognito joins the MVP. Its costs at small user counts are low, but should be confirmed in the Phase 8 cost estimate.
- Because sessions live in PostgreSQL, the backend can later run several instances without sticky sessions, and no Redis is needed. The cost is one small table and a database read per request.
- A public API for third parties, if ever built, would add token-based authentication separately.

## Revisit when

A public or programmatic API is introduced, organizations or teams are added, or several backend instances are needed.
