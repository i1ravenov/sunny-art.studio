# ADR-003: Vector storage and embeddings

- **Status:** Proposed
- **Date:** 2026-12-18
- **Decision IDs:** D-10
- **Related:** ADR-004, ADR-009; plan §4.3 (`chunk`), §6.9

## Context

RAG must support semantic search, metadata filtering, project-level isolation, source references and relevance ranking (spec §8.4). The specification names PostgreSQL with pgvector and says no separate search engine is needed for the MVP.

## Problem

We need to pick an embedding model (which fixes the vector dimension, and so the schema), an index type, and a way to keep search strictly within one project.

## Considered alternatives

| Area | Options |
|---|---|
| Store | **pgvector in the primary PostgreSQL** (as specified) · OpenSearch · a dedicated vector database |
| Embedding model (Bedrock) | **Amazon Titan Text Embeddings V2** (256/512/1024 dimensions) · Cohere Embed (English or multilingual) |
| Dimension | **1024** (best recall from Titan V2) · 512 (half the storage, slightly lower recall) |
| Index | **HNSW, cosine** (good recall and latency, no training step) · IVFFlat (needs representative data to build lists; worse when data changes) · none (exact scan; fine for small tables) |

## Decision

- Store embeddings in `research.chunk.embedding vector(1024)` together with `embedding_model`, so a model change can be detected.
- The default model is **Titan Text Embeddings V2 at 1024 dimensions**, subject to availability in the chosen region (D-09). It is accessed only through the `EmbeddingGateway` interface.
- Use an HNSW index with `vector_cosine_ops`. Every query is constrained by `project_id` (a required parameter of the retriever). Optionally narrow by snapshot or source.
- Require pgvector ≥ 0.8, so iterative index scans can keep recall up under selective filters. Checked on 2026-12-18: RDS for PostgreSQL has offered pgvector 0.8.0 since November 2024 (PostgreSQL 17.1+, 16.5+ and earlier lines), so the plan targets RDS PostgreSQL 17 and the `pgvector/pgvector:pg17` image locally. At MVP data sizes, an exact scan with the filter is an acceptable fallback.
- Normalized text stays in PostgreSQL (`source_snapshot.content_text`, `chunk.text`). Raw files live in S3.

## How it works

HNSW is a layered graph of nearest-neighbor links: a search walks from coarse layers to fine ones and checks a small fraction of the vectors. When a `WHERE project_id = …` filter is applied *after* the approximate search, many candidates can be discarded, leaving too few results. Iterative scans (pgvector 0.8) keep searching until enough rows pass the filter. Cosine distance suits text embeddings because it compares direction (meaning) rather than magnitude.

## Consequences and trade-offs

- One datastore: transactional consistency between chunks and metadata, simple backups, no synchronization pipeline.
- Changing the embedding model or dimension requires a migration plus re-embedding. Mitigation: the model recorded per row, and batch re-embedding tooling.
- At very large scale, pgvector tuning (memory, `ef_search`, partitioning) gets harder than with a dedicated engine.
- Hybrid lexical plus vector search is possible inside PostgreSQL (`tsvector`) without new infrastructure, if needed later.

## Revisit when

The chunk count reaches millions, p95 retrieval latency exceeds its target, or multilingual research becomes a requirement (consider a multilingual embedding model).
