package io.github.hgwdwi.tsubakireader.next

import org.junit.runner.RunWith
import org.junit.runners.Suite

/**
 * Runs fixture preparation and process-death verification under one instrumentation
 * invocation. A comma-separated AndroidJUnitRunner class selector only executed the
 * first class on the emulator, so the suite is the single selectable test entry point.
 *
 * The restore-retry regression runs first and cleans its fixture. MangaMainActivityUiTest
 * then fixes method order and runs the process-death fixture-producing flow last; the verifier
 * launches a fresh MainActivity while that Room/offline fixture remains.
 */
@RunWith(Suite::class)
@Suite.SuiteClasses(
    MangaStartupRestoreRetryUiTest::class,
    MangaMainActivityUiTest::class,
    MangaProcessDeathRestoreVerificationTest::class,
)
class MangaProcessDeathAcceptanceSuite
