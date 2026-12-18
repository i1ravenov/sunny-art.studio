# ADR-010: External search provider

- **Status:** **Accepted, conditional** (2026-12-18): Tavily is the initial provider candidate, subject to the verification gate below.
- **Date:** 2026-12-18
- **Decision IDs:** D-08
- **Related:** ADR-006; plan §6.6 (nodes 3–5), §11 (SEC-09 to SEC-11)

## Context

External retrieval goes through configurable providers behind an abstraction (spec §8.1). Results must preserve the query, provider, title, URL, snippet, timestamp and metadata. The specification names no provider.

## Problem

The vertical slice (Phase 3) needs one real provider. Providers differ in cost, rate limits, result quality, extra features (extracted content, recency filters) and **terms on storing results**.

## Considered alternatives

| Option | Characteristics | Fit |
|---|---|---|
| A. A plain web-results API (for example Brave Search API) | Ranked results with snippets; we fetch and extract pages ourselves | Good: provenance and content hashing stay under our control |
| B. An LLM-oriented search API that returns extracted page content (for example Tavily, Exa) | Fewer fetches; convenient | The content comes through a third party's extraction, which weakens provenance; we would still fetch originals for hashing and quotes |
| C. Scholarly APIs (OpenAlex, arXiv, Semantic Scholar) | Free or low cost; structured metadata; authoritative papers | Narrow coverage; better as a second provider |
| D. Bedrock-native web grounding (if available in the region) | No extra vendor | Less control over provenance; verify availability |

## Decision

- Define `SearchProvider` (a protocol): `search(query, *, max_results, recency=None) -> list[SearchHit]`. Every call is recorded in `search_query`, `search_result` and `provider_call`.
- **Initial provider: Tavily** (your decision). Tavily is an option-B provider, so it is used for **discovery only**: we take result URLs, titles, snippets and ranks, do not request Tavily's extracted page content, and never use it as evidence. Every page is still fetched, hashed and stored by our own SSRF-guarded fetcher, which keeps quote verification (ADR-006) intact.
- **Verification gate before integration (Phase 3 entry):** current pricing and the monthly spend you accept; rate limits; terms on storing and caching results (we keep them as provenance records per execution); and where and for how long Tavily keeps the queries we send. Queries are derived from users' questions and leave AWS, unlike model traffic, which stays in the EU (ADR-009). The result is recorded here.
- **Fallback:** if the gate fails, use a plain web-results API (option A, for example Brave Search API). The `SearchProvider` protocol makes that a configuration change plus one adapter.
- `FakeSearchProvider` serves results that point to the local fixture site, for tests and local development.
- Consider a scholarly provider (type C) as the second provider after Phase 4.
- The API key is stored in `.env` locally and in Secrets Manager on AWS. Never committed.

## How it works

The search provider only *discovers* candidate URLs. Content always comes from our own SSRF-guarded fetcher, so each piece of evidence points to text we retrieved, hashed and stored ourselves. This is what makes quote verification (ADR-006) possible.

## Consequences and trade-offs

- An extra fetch per selected result (latency and failures). Handled by bounded parallelism, caps, and failures recorded as data.
- Provider terms may restrict caching of results. We store results only as provenance records, scoped to the execution.

## Revisit when

Result quality on the benchmark is weak, costs exceed budget, or specialized domains need scholarly sources.
