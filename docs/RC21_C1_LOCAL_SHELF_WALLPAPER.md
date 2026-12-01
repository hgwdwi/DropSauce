# RC21-C1 local shelf personalization

RC21-B exact SHA d3c6fdba12d35e020ac476386bdbf432e1597728 succeeded in CI run 46585523868 and has preview artifact 15457768202. That artifact contains both online and native EPUB/TXT wallpaper support, not merely A.

C1 adds a third independent local wallpaper scope (SHELF), separate from EPUB and ONLINE. Local library overflow menu opens a Compose dialog with local image picker, remove action, preview and 0–15% image opacity. The list's existing RecyclerView receives a fixed cropped wallpaper drawable only when an image is available and opacity is nonzero. No changes to global list layouts, covers, selection, imports, progress, categories or book files. The original RecyclerView background is restored on remove/zero/failure/view destruction. No persistent URI grant or new permission. Artwork uses the existing no-backup storage and import size bounds. Settings updates on fragment result and resume; actual behavior must be tested on device.

C1 does not implement online shelf wallpaper, translucent cards, global theme editing, or custom colors. The card itself keeps its existing material color; some dense layouts may cover the background substantially. CI and real-device checks are pending; do not claim them as passed. No version bump or merge. Next: verify C1 compile and build, then online shelf and contrast-preserving card options.
