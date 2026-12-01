# RC16-A — shelf management audit and smart collection foundation

Base RC15 candidate: 215a32c094732f228f8c03c6f47e707d1b3ddd7e. RC15 workflow run 46558783318 had passed exact SHA and all five resource audits when inspected; build and device gates remain open. Reconcile any later RC15 fixes before promoting RC16.

## Reuse, not duplicate
- Native favourites already support multiple categories, source tags, sorting, category tracking/download options, transactional add/remove, and undo. LocalListViewModel already classifies ALL/COMICS/NOVELS, preserves selected shelf, filters tags and delegates deletion to the local use case.
- Legado online shelf already supports query/status/sort/group, source availability, alternate editions, visible selection, hidden-selection count, batch grouping/removal and exact unchanged-entry validation. Registry is capped at 200 books/2 MiB and written atomically. Preserve existing group, progress, bookmark, cache and source-fingerprint behavior.
- RC8 overview/search/navigation already separates local and online identities. Never model online URLs as local file paths; avoid cross-source deduplication and automatic checkpoint migration.
- Native category and online manual group are not equivalent; don't auto-convert or overwrite either. Native user labels should reuse category memberships where practical; online multi-label metadata must have explicit storage, deletion, rename and portability rules. Existing source-provided tags are not user labels.

## Phases
A: source audit and pure local smart online collections. OnlineSmartShelf has seven overlapping views (all, saved checkpoint/resume, no saved checkpoint, recent checkpoint in seven civil days, recently added in seven civil days, ungrouped, unavailable). Timestamp windows exclude future values. Availability reflects local reviewed source metadata, not a network probe. A checkpoint does not prove completion or active reading. Added five JVM test declarations.
B: integrate smart collection filters/counts into existing online shelf dialog; preserve search/sort/group/status composition, explicit empty states, exact batch selection, lifecycle and local-only data. Avoid duplicate controls; localize all new labels.
C: online user labels: design bounded normalized multi-label metadata, explicit mutation and stale-entry checks, safe persistence and backward compatibility; review backup integration before enabling portability. No source payload/URL exposure in new displays.
D: native categories and local shelf management: inspect existing actions, provide useful bulk operations/filters without changing file-delete semantics. Do not silently alter category membership or move/delete original files.
E: privacy, restoration, selection/filter edge cases, accessibility, rotation and regressions; no forced merge or source network fetch from smart views.
F: exact-SHA CI, resource audits, tests, strict lint, instrumentation compile, preview APK and device acceptance. Inherit RC14/RC15 acceptance gates.

A only adds pure metadata logic/tests and this document, with no changes to UI, persistence, backup format or network access. Tests declared, not run; RC16 workflow not yet created. The plan deliberately distinguishes checkpoints from unread/finished status and treats smart views as overlapping, not a partition.
