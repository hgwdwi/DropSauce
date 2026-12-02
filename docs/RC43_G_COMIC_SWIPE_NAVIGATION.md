# RC43-G — Comic swipe navigation

## Parent
- RC43-F branch: `feat/rc43f-comic-stress-tests`
- RC43-F candidate at branch point: `b5a2ec8a63d813dd6c6f0e7b48a8cf64b15fd046`
- RC43-G branch: `feat/rc43g-comic-swipe-navigation`

## Scope
Add horizontal swipe navigation to the existing source-neutral comic reader without changing source resolution, image decoding, caching, progress persistence or novel-reading behavior.

## Interaction
- A selectable reading-direction control supports right-to-left manga and left-to-right comics.
- In right-to-left mode (the default), swipe right advances and swipe left returns.
- In left-to-right mode, swipe left advances and swipe right returns.
- The gesture must exceed a 56 dp touch threshold before it changes the page.
- Gestures at the first/last page do not move outside the chapter.
- A one-page chapter cannot change its page index.
- Existing previous/next controls remain available as accessible alternatives.
- Vertical scrolling inside long-strip pages remains owned by the existing LazyColumn; only horizontal drags are used for page navigation.
- Navigation is ignored while an automatic progress checkpoint is being committed.

## Automated coverage
- Left/right mapping in both reading directions.
- Sub-threshold gestures.
- Exact-threshold behavior.
- First/last-page bounds.
- Single-page chapters.
- Full JVM unit suite, strict Preview lint, Android instrumentation compilation and Preview APK build.

## Evidence limits
The pure navigation policy is unit-tested and the Compose gesture integration is compiled by Android CI. This phase does not claim physical-device gesture acceptance; swipe feel, nested vertical-scroll interaction and accessibility should be checked on the target device.

## Release gate
Do not merge or release until the RC43-F parent is accepted, all RC43-G CI steps pass, and the gesture behavior is checked on the target Android device.
