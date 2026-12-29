# DDD AI-Agent Friendly PIM Platform — Repo Docs

> **Historical snapshot.** This page preserves its original scope and evidence. See the [live recovery tracker](../recovery/remediation-tracker.md) for current progress and the verified runtime.


This guide explains how the **Product Information Management (PIM)** platform works in Phase 1, starting from a single real product-lifecycle flow rather than a directory tour.

## What Problem This Repo Solves

Retailers need a single source of truth for product families, variants (SKUs), digital assets, regional overrides, and channel syndication—while keeping domain rules isolated from database and framework details so both humans and AI agents can safely evolve each bounded context.

## Scope

- **Covered:** The Phase 1 Java backend (`backend-java/`), API contracts (`contracts/`), and local infrastructure (`infra/`).
- **Not covered:** `ai-python/` and `frontend/` (both are empty placeholders reserved for later phases).

## Where to Start

1. **Follow one real run:** [One Real Run: Creating and Enriching a Product](walkthroughs/one-real-run.md) traces an HTTP request from the REST controller through domain validation, persistence, and outbox event dispatch.
2. **Locate code by responsibility:** [Code Map](code-map.md) maps every first-party module in `backend-java/` and `contracts/`.
3. **Deep-dive concepts:** [Product Lifecycle & Outbox](modules/product-lifecycle.md) explains optimistic-locking retries, publishability gating, and transactional outbox delivery.
4. **Look up terms:** [Glossary](glossary.md) defines domain and architecture terms used across the guide.
5. **Check evidence & history:** [Source Evidence](references/source-evidence.md) and [Change Log](change-log.md).

Evidence status: Confirmed unless noted.
