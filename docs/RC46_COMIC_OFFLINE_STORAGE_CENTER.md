# RC46 — Comic offline storage center

## Parent
- RC45 branch: `feat/rc45-work-level-offline-library-management`
- RC45 candidate SHA: `c1eac679cc0213d9229126d94979d5aba8690799`
- Candidate branch: `feat/rc46-comic-offline-storage-center`

## Changes
- Expose the configured byte budget from the dedicated offline comic store.
- Build a storage overview with actual used bytes (chapter manifests plus verified page payloads), budget, remaining capacity, utilization, work count and chapter count.
- Warn at 75% usage and mark critical at 90%; over-budget values clamp remaining capacity to zero and utilization to 100%.
- Rank all offline works by verified downloaded page payload bytes, with deterministic tie-breaking and a bounded top-five list.
- Let users select a large work for cleanup from the dashboard; selection includes every stored chapter for that work, even when hidden by the current search or pagination.
- Reuse the existing explicit batch-delete confirmation and validated opaque chapter-ID deletion path.
- Add English, Simplified Chinese and Japanese strings.
- Add unit coverage for storage aggregation, ordering, thresholds, empty/over-budget states and configured budget reporting.

## Storage accounting boundary
- The dashboard reports the dedicated offline comic store only.
- Its total-used figure includes manifest metadata and verified page payload files.
- Per-work size is the sum of verified downloaded page payload bytes in its chapter records.
- The shared generic `PageCache` is deliberately not cleared or counted: it is an LRU cache shared with other app content, and its current API has no per-comic inventory or selective-delete operation. Calling its global clear method here would delete unrelated cached manga pages. A future cache-inventory API must be added before offering safe cache cleanup.

## Safety
- No on-disk schema migration.
- No automatic deletion or eviction from this dashboard.
- Selecting a large work only stages chapter IDs in the existing selection model; the user must explicitly invoke the existing delete action and confirm.
- Existing store capacity/eviction rules remain authoritative.
