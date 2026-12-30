# Synthetic Vietnamese campaign asset demonstration

## Shared business case

A scoped campaign requester asks which reviewed product images are suitable for Vietnamese marketing on Orchard. The interval is **1 February 2027 00:00 UTC to 8 February 2027 00:00 UTC**, with an exclusive end. The scope is market VN, channel ONLINE, destination synthetic-orchard and purpose CAMPAIGN_MARKETING. Assessment starts on 31 January. Orchard and Harbor are fictional. Rights-holder names, licence records and evidence IDs are synthetic, with no commercial grant implied.

Reuse LOCALE-SKU and the vi-VN regional representation from the REC-LOC-001 fixture. Pin the actual immutable Catalog release and regional revision when DAM-002 runs. DAM-001 supplies metadata and rights only. The four cases have stable synthetic IDs in [SyntheticDamCampaign](../../backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/SyntheticDamCampaign.java).

| Asset | Rights facts | Expected result |
| --- | --- | --- |
| Orchard hero | Reviewed Orchard marketing rights cover the entire requested period | Suitable based on known rights |
| Orchard short term | Reviewed rights end 4 February 00:00 UTC | Exclude because the licence ends during the period |
| Harbor only | Reviewed rights cover Harbor marketing | Exclude because the requested destination is outside scope |
| Unverified detail | Declared scope and period lack approved evidence | Exclude because usage rights are unverified |

Suitability assesses a proposed interval against the known licence revision and current review state. Current rights coverage is evaluated separately at an instant. A future hold, withdrawn licence, superseding release or regional change can alter the decision. Current distribution and retrieval will also require independent checks at use time.

## Shared metadata and ownership

These stable IDs are proposed descriptors for the existing semantic catalog. They describe a reviewable model and are outside the current published manifest.

| Concept | Meaning and database grain |
| --- | --- |
| dam:digital-asset | DAM-owned creative identity. One stable asset ID with many revisions. Asset identity does not identify bytes or grant rights. |
| dam:asset-revision and dam:licence | One immutable asset/version row with title, provenance, reviewer, evidence and a rights snapshot. The lab has one stable licence ID per asset, with asset and licence versions advancing together. Database recording time identifies when the revision was recorded. |
| dam:rights-holder and dam:usage-restriction | A named fictional grantor with stable ID and distinct reviewer attribution. A revision has one exact purpose, market, channel, destination and half-open UTC validity interval. Unverified and withdrawn rights fail closed. |
| catalog:product-asset-reference | Future Catalog-owned edge from an exact release member to an asset revision and licence version with role and reviewed evidence. A release can reference many assets and an asset can appear in many releases. Historical edges remain separate from current rights or authorization. |
| localization:regional-representation | Existing locale revision linked to the same immutable base release. Locale and destination remain independent scope dimensions. |
| dam:binary-object and dam:rendition | Future binary digest, length and media identity, with a separate storage address. A rendition identifies its input binary, asset revision, transformation version and verified output. |

Candidate GraphQL coordinates are **ProductRelease.assetReferences**, **ProductRelease.regionalRepresentations** and **ProductAssetReference.assetRevision**. Scope traversal to the exact authorized release and its references. Future typed operations **evaluateCampaignAssetSuitability** and **retrieveApprovedRendition** require separate owner approval. The server owns licence evaluation and rechecks current authority before retrieval. Field visibility must protect reviewer and raw licence details and storage addresses. The agent has no unrestricted joins, direct storage access or authority derived from metadata. Maintain compatibility, recorded/effective time definitions, and executable conformance under the existing publication process.

## Increment contracts and acceptance

**[REC-DAM-001](tasks/m6.md#rec-dam-001)** owns the approved rights foundation. Verify all four results, active and expired legacy hydration without mutation, exact licence boundaries, scoped review and reads, invalid definitions, restart and idempotent notice staging. Downstream increments will use the reviewed DAM identity and revision contract. This increment introduces no product reference, binary or public binding.

**[REC-DAM-002](tasks/m6.md#rec-dam-002)** requires separate confirmation. Bind exact DAM asset, revision, licence, evidence and role to the immutable Catalog release and reviewed regional revision. Verify unauthorized and stale references, superseding release, licence expiry and preservation of historical edges. Proposed policy is to suppress the affected asset and require a reviewed replacement when the role is mandatory. Withdrawal of the entire listing requires an explicit Channel/Compliance decision. Use existing readiness and exact publication-attempt boundaries where applicable.

**[REC-DAM-003](tasks/m6.md#rec-dam-003)** is authorized for the four original PNGs, one private S3-compatible lab bucket and one deterministic thumbnail specification. The [connected binary increment](#dam-003-private-binary-implementation) verifies identity, bytes, authority, retry and cleanup. The binary and rendition records confer no usage rights.

## Final integrated evidence

Use the same four cases through the implemented Catalog, DAM, Localization and delivery boundaries. Return authoritative rights lineage, exact release and regional references, results with temporal exclusion evidence, and authorized rendition retrieval for a suitable asset. Exercise changed rights and a current Compliance hold while retaining previous references and assessment evidence. Keep prospective suitability, current distribution, and actual historical use separate.

A deterministic scoped GraphQL or semantic consumer can verify the approved contracts after source-owner and integration review. Genuine AI discovery, query composition and reasoning evaluation remain subject to SEM-001, REC-AI-004 and live activation gates. This workstream does not expand historical SEM-001 acceptance. The [consequences index](consequences/index.md) tracks future publication and consumer obligations. The [master tracker](remediation-tracker.md#rec-dam-001) remains the status source.

## DAM-002 campaign composition and DAM-003 handoff

The synthetic Orchard policy requires at least one currently eligible, reviewed **PRIMARY** image. **GALLERY** images are optional. The Catalog composition pins one release member, exact vi-VN regional version and an immutable approval of exact asset and licence versions for this campaign. The four associations remain visible to the authorized assessor as evidence. A candidate without matching rights on approval cannot become distributable by association alone. Orchard short term can be reviewed in advance because the licence overlaps the campaign. Current use waits for the licence start and ends at expiry. It fails suitability for the full campaign. A gallery loss does not withhold an otherwise-ready product. Loss of the primary requirement withholds the campaign readiness decision. Current DAM rights are queried separately for every read, and a revision mismatch requires a new reviewed composition. An already-distributed asset may need an exact image replacement or withdrawal under a separately agreed destination policy.

For DAM-003, keep the Catalog reference stable and resolve binary representations from the reviewed DAM asset revision. The proposed ingestion contract accepts a small bounded synthetic image, validates actual media and length, computes a SHA-256 content identity, and records the private object key and verified immutable object version separately. A retry uses a stable upload operation identity and verifies content before reusing a stored object. A thumbnail is identified by exact input digest, transformation version and output digest. One durable effect per input and transformation is the lab goal. Retrieval accepts an exact release, approved asset reference and representation ID under a scoped grant. It must reevaluate current licence, release, Compliance and permitted use before returning bytes. A missing, stale, corrupted or unapproved binary or thumbnail returns unavailable. The destination does not receive raw storage credentials or a public URL.

The smallest proposed implementation is one private S3-compatible fixture bucket, the four authorized PNG fixtures capped at 1 MiB and 1024 pixels per side, and one deterministic PNG thumbnail constrained to a 128-pixel bounding box. Use original test graphics created for this demonstration. Prove verified bytes, retry, duplicate effect, unavailable storage, unauthorized retrieval, and isolated orphan cleanup. A deterministic consumer can then verify the complete approved journey after separate scope confirmation. GraphQL publication, external distribution and live-model reasoning retain their own gates.

## DAM-003 private binary implementation

[REC-DAM-003](tasks/m6.md#rec-dam-003) uses the four original synthetic PNG fixtures in [dam-campaign test resources](../../backend-java/pim-bootstrap/src/test/resources/dam-campaign). The fixture for the Orchard hero is padded with an ignorable PNG chunk during the test to exercise the exact 1 MiB limit. The approval, market, destination, locale and period come from the existing shared campaign. The approved binary path is an explicitly assembled lab service within `pim-bootstrap` with a scoped uploader, a separate processor and the existing authorized campaign reader.

| Proposed semantic ID | Authority, grain and relationship |
| --- | --- |
| `dam:asset-binary` | DAM owns one immutable original binding per `(asset_id, asset_version)`. The database uses a foreign key to the exact reviewed DAM revision. A binary UUID identifies the binding. SHA-256 and byte count verify the content. Equal bytes across distinct revisions confer no shared authority or retention rights. |
| `dam:private-object-reference` | The adapter resolves the binary UUID or rendition UUID to a private object address. Object storage persists the bytes. Address and bucket are internal fields unavailable to campaign consumers. PostgreSQL binds the expected content digest to each authorized representation. |
| `dam:rendition` and `dam:rendition-specification` | One assigned thumbnail UUID per binary binding and specification in this lab. The exact original digest is its input. `jdk-png-argb-nearest-128-v1` denotes the built-in JDK PNG reader/writer, nearest-neighbour ARGB output, aspect ratio rounded to the nearest pixel and no upscaling. The row records output dimensions, length and SHA-256 once verified. |
| `dam:binary-processing` | `dam.campaign_binary` records one row per binary binding, with reservation actor and time, verification times, phase, bounded attempt counts and lease generation. These are technical processing facts. Licence intervals, review and Compliance authority come from their own authoritative records. |
| `dam:campaign-representation-retrieval` | Governed read of `ORIGINAL` or `THUMBNAIL` for an exact, authorized campaign, Catalog release and reviewed asset revision. The service reads fresh DAM, localized release and Channel/PIM eligibility before and after the integrity-checked object read. The approved reader receives verified bytes and business representation metadata. |

PostgreSQL commits the reservation before the first object write. Original and rendition verification each advance the durable phase through a short transaction. The worker claims an exact pending identity in a separate transaction using a 30-second lease and generation and allows at most three attempts per stage. The caller can resume an interrupted stage with the same identity and exact original bytes. A stale worker cannot finalize a newer claim. No database transaction remains open during signed storage requests.

Cleanup applies to incomplete original reservations at least one minute old with no active claim. The store commits an `ABANDONED` tombstone before deleting the reserved object. Cleanup can retry the same address after a failure or a late object write. It leaves committed originals and renditions in place, including those referenced by any retained release. A retained original with an exhausted rendition budget stays unavailable for this binary retrieval service pending operator review. The service withholds missing or corrupt bytes. Repairs require the exact verified digest and identity. PostgreSQL and object storage remain separate failure domains.

The connected runner is [verify-dam-campaign.sh](../../infra/recovery-ops/verify-dam-campaign.sh). The repository MinIO image could not be pulled in this environment. The runner uses the pinned SeaweedFS 3.85 S3 gateway image, one loopback-only private bucket, disposable PostgreSQL 16 and curl SigV4 requests. Synthetic credentials are created per run. JDK PNG behavior was assessed headless on Eclipse Temurin 25.0.2+10 and curl 8.14.1. Changing the codec runtime or rendition algorithm requires byte-level regression verification and a new specification identity if the encoded bytes change.

### Connected campaign result

The deterministic consumer loaded the exact Catalog release, reviewed vi-VN regional revision and Orchard asset composition from PostgreSQL. It fetched bytes through the authorized service from the real private bucket.

| Asset | Suitability for `[2027-02-01T00:00Z, 2027-02-08T00:00Z)` | Operational retrieval for this campaign |
| --- | --- | --- |
| Orchard hero | Suitable for the full period | Withheld on 31 January before rights start. Authorized original and 128 × 64 thumbnail at the start. Withheld at the exclusive licence end, after a rights withdrawal during an otherwise valid window, and after a separate committed Compliance hold. |
| Orchard short term | Outside the interval. Rights end at 4 February 00:00Z. | Withheld for the full-period request even while the shorter licence is in force. At expiry the optional gallery role leaves campaign publication readiness satisfied by the hero. |
| Harbor only | Outside Orchard destination scope. | Withheld despite a ready binary and thumbnail. |
| Unverified detail | Insufficient verified rights evidence. | Withheld after worker restart and successful thumbnail verification. Upload and processing do not establish rights. |

At the hero's exclusive end, current PIM product readiness and the history of the approved composition remained intact. The required primary check withheld campaign readiness. Supersession withheld the old current view without changing its historical reference. The deterministic check verifies these service contracts and integrity. Semantic consumption and model reasoning require their separate evaluation.

### Scoped semantic and GraphQL consumer proposal

Extend the existing versioned semantic publication with descriptors for the concepts above and the DAM-002 release-to-asset relationship. Publish a bounded fragment covering a proposed `CatalogRelease.campaignAssetAssessment` field, the associated exact `RegionalRepresentation` reference and the list of governed campaign asset results. The typed selection evaluates the exact approved campaign scope and period. The resolver composes authorized service results for that immutable release and regional revision. It exposes asset role, exact revision, full-period suitability and exclusion code, applicable validity dates, separately identified current authorization and authorized opaque evidence references. Market, locale and destination remain distinct. No address, credentials, binary bytes, raw reviewer records or generic cross-domain joins appear in the fragment.

The draft adds a scoped release root because the existing `Query.product` describes working SKU data. An assessment takes an exact approved campaign ID. The server resolves its pinned destination, market, purpose and interval, and verifies its relationship to the requested release.

```graphql
query OrchardCampaign($scope: ID!, $release: ID!, $campaign: ID!) {
  catalogRelease(scopeId: $scope, releaseId: $release) {
    id
    version
    campaignAssetAssessment(campaignId: $campaign) {
      destination
      market
      purpose
      startsAt
      endsBefore
      regionalRepresentation { id version locale }
      assets {
        assetId
        assetRevision
        role
        prospectiveSuitability
        currentDistribution
        exclusionCode
        rightsStart
        rightsEndBefore
        evidenceRef
      }
    }
  }
}
```

Keep byte access as a separate, explicit governed read with exact campaign/release and asset revision, plus representation kind. Use the existing service permission and current-state checks for every call. A prospective suitability result or historical approval does not grant that operation. The same approval versions and evidence references remain available through the separately authorized historical read when distribution is denied. An observed external distribution, replacement or withdrawal would require its own exact destination evidence.

Before exposing a consumer binding, DAM and Catalog/Localization owners must approve identities, relationships and evidence disclosure. Channel and Compliance must approve the current-authorization semantics and withholding codes. The AI integration lead must review the descriptor, scoped GraphQL fragment, operation schema and default-deny grants. Then validate published coordinates, exact identity and version handling, denial across scopes, temporal boundaries, error redaction, and provider/consumer parity with the deterministic Spring AI executor. This is a downstream review outside the historical SEM-001 acceptance scope. All live-model and provider gates remain applicable.
