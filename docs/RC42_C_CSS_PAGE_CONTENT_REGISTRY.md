# RC42-C — CSS Page Content and Unified Source Registry

## Parent baseline

- RC42-B branch: `feat/rc42b-mihon-comic-adapter`
- RC42-B commit: `a963096fd0006267251de9f2899729bba64fb9a1`
- RC42-C branch: `feat/rc42c-css-page-content-registry`

## Scope

- Implement `ComicPageContentProvider` for the restricted custom CSS manga adapter.
- Route CSS page bytes through the same `ComicPageContentLoader` contract used by Mihon.
- Add one unified registry that assembles eligible Mihon manga extensions and configured custom CSS sources.
- Preserve source-specific transport and policy boundaries.

## CSS image transport

- Uses the existing workshop HTTP client, which disables redirects and retries.
- Revalidates the image URL against the source origin or the explicitly configured image-only CDN origin.
- Accepts only JPEG and PNG.
- Enforces the existing 4 MiB response cap while streaming.
- Validates the decoded image signature and dimensions through `androidIllustrationBounds` and `NovelIllustration`.
- Returns a source-owned in-memory OkHttp response so a generic reader does not silently replace the restricted transport with its default client.
- Binds the response to the exact requested page URL and rechecks the source permission after loading.

## Unified registry

- Includes installed Mihon catalogue sources, excluding novel extensions.
- Applies the user's Mihon extension content-warning filter before sources become discoverable.
- Includes configured custom CSS sources with stable `custom-css:<uuid>` IDs.
- Keeps disabled CSS sources in the descriptor snapshot, but their operations fail closed.
- Rechecks the custom source's enabled state against the persistent registry before and after network operations.
- Uses IO dispatch for persistent registry reads.

## Tests

- CSS page content is returned through the shared loader as a source-owned response.
- Unregistered or stale page identities are rejected before network loading.
- If permission is revoked while an image is loading, the response is closed and not returned.
- Existing CSS URL, CDN-origin, MIME, size, and image validation rules remain authoritative.

## Limitations

- This adds the unified registry as an integration seam; the main Explore/reader UI has not yet been migrated to enumerate every adapter from it.
- Mihon extension requests still use the existing `MangaRepository` and extension-owned `getImage()` override.
- No live third-party source or physical-device acceptance is claimed by unit tests.

## Verification

- RC42-C CI runs the full JVM unit suite, strict Preview lint, instrumentation compilation, and Preview APK build.
