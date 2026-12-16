package io.github.hgwdwi.tsubakireader.next

import org.junit.runner.RunWith
import org.junit.runners.Suite

/**
 * Runs fixture preparation and process-death verification under one instrumentation
 * invocation. A comma-separated AndroidJUnitRunner class selector only executed the
 * first class on the emulator, so the suite is the single selectable test entry point.
 *
 * MangaMainActivityUiTest fixes method order and runs the fixture-producing flow last;
 * the verifier then launches a fresh MainActivity while the Room/offline fixture remains.
 */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    MangaMainActivityUiTest::class,
    MangaProcessDeathRestoreVerificationTest::class,
)
class MangaProcessDeathAcceptanceSuite
