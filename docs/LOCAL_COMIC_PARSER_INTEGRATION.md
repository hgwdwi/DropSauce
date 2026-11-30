# Local comic parser integration tests

These five AndroidJUnit4 tests run the production LocalMangaParser against original, temporary PNG/ZIP fixtures in the application's private cache directory.

Run on a dedicated emulator or test device:
```sh
./gradlew :app:connectedGithubDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=org.koitharu.kotatsu.local.data.input.LocalComicParserIntegrationTest
```

Coverage: flat CBZ, ZIP chapters, image directories, stable IDs, rejected corrupt archive and unsupported plain text. The cover check verifies the parser's referenced archive entry decodes via Android BitmapFactory, not the actual reader's image pipeline.

Not covered: SAF file picker, SingleMangaImporter transaction and collision behavior, real CBR conversion, PDF rendering, image viewer UI, persisted reading progress. Source review shows importFile currently writes to the final destination before parsing; failed archive import cleanup and same-name collision protection need a separate regression and fix. Do not use personal library files for these tests.

Status: authored; not compiled or executed. This branch does not auto-trigger the running widget workflow. Integrate into CI after existing emulator tests have been diagnosed.
