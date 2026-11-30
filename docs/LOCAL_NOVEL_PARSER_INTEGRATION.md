# Local novel parser integration tests

Five focused AndroidJUnit4 cases using production TxtNovelConverter, EpubParser and LocalMangaParser:
- UTF-8 and GB18030 automatic decoding, chapter detection, EPUB generation, escaped XHTML content and TOC/spine consistency.
- Metadata and explicit spine ordering independent of ZIP and manifest order, chapter URI resolution and synthetic pages.
- Multi-volume natural ordering, stable IDs on reopen and novel shelf classification.
- Rejection of a ZIP without EPUB container/OPF.

The synthetic metadata fixture tests parser behavior, not full EPUB specification compliance. No personal files or network access are needed. Tests are authored but not yet compiled or executed.

Run on an isolated emulator:
```sh
./gradlew :app:connectedGithubDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=org.koitharu.kotatsu.local.data.input.LocalNovelParserIntegrationTest
```

Not covered: actual SAF picker, TTS playback, persisted reading position, EPUB renderer layout, cover display, or navigation clicks. Branch is based on the safety-import candidate and retains earlier comic tests; integration and CI are pending.
