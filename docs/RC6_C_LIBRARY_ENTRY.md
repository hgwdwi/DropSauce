# RC6-C — Library entry integration

Base candidate: RC5 425865357eecb73b596dbaf9d3525aaf7cb5397b (CI build #56 successful; device gates still pending).

## Implementation

- The existing LocalListFragment header retains the All / Comics / Novels single-selection group.
- A separate full-width Online shelf action opens OnlineNovelShelfDialog from any local shelf selection. It does not switch the local filter or insert online URLs into the local file-backed repository.
- The action uses existing three-language shelf resources, checks saved FragmentManager state, and prevents duplicate dialogs with a stable tag and synchronous show.
- Local list search, sorting, importing, selection, deletion and progress data are unchanged. Online favorites remain in the independent durable registry; their reading positions and disposable caches retain RC5 semantics.
- The source-management entry remains available. A unified mixed grid, remote favorites sync, cover fetching and whole-book downloads are not part of RC6-C.

## Device acceptance (not yet run)

1. Enter local library in All, Comics and Novels; verify the action appears in every mode.
2. Open and close the online shelf; confirm the original local filter and list scroll remain intact.
3. With no online favorites, verify the localized empty state.
4. Save a supported online novel via source search, return to local library, open it directly from the new entry, and resume its position.
5. Remove a favorite; confirm local files, reading progress and cache are not deleted.
6. Modify/remove its source; verify saved entry remains visible but cannot reopen via an invalid source.
7. Rapidly tap the action, rotate, background and restore; verify no duplicate dialogs or state-saved transaction errors.
8. Verify small screens, landscape, large text, TalkBack, Chinese/English/Japanese and regression of local imports and local multi-select deletion.

## Evidence

Static review only: five unique layout IDs, original single-selection contract retained, matching Kotlin click listener and FragmentManager guard. Android resource compilation, full unit suite, strict lint, instrumentation compile, APK and device checks remain pending for RC6.
