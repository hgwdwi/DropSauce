# RC21-A — custom online novel wallpaper

Based on verified RC20 ac7b2b3334f0d7a29e8d224b0d30f5a6a15d21cd. RC20 remains unchanged.

Implemented global online-novel-reader wallpaper selection via Android GetContent, live preview, replace/remove, persistent 0–15% image opacity (default 8%), cropped fixed backdrop behind the scrolling body only, and existing theme/typography preservation. JPEG/PNG/WebP decoded via BitmapFactory (first frame if applicable), 32 MiB input cap, 64 million source-pixel cap, 2048 edge cap after sampling. PNG re-encode removes original metadata and is saved using AtomicFile in noBackupFilesDir; no network access or persistent URI grant. No wallpaper when no image is selected. Existing settings reset restores opacity but explicit Remove removes the image. Source EXIF orientation is not handled explicitly in this first implementation. Actual readability, performance and recreation/device picker behavior are not yet verified. No universal accessibility guarantee.

New resources in English, simplified Chinese and Japanese. JVM test covers opacity range and preset preservation. New CI derives from RC20 strict gates, exact SHA Preview only. No version bump, production release or merge.

Next: unify wallpaper storage and theme policy for EPUB/TXT, library/background settings and user-selectable theme palette; design contrast-preserving modes for richer wallpapers. Test actual device behavior and memory before expanding. Do not claim global theme support yet.
