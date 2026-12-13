package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExecutionPolicy
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Confirms Android 15/16 emulator policy without installing or executing any third-party extension. */
@RunWith(AndroidJUnit4::class)
class MihonExecutionPolicyDeviceTest {
    @Test
    fun sdkEmulatorRespectsTheGoDaExecutionBoundaryWithoutRunningGoDa() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identity = MihonExecutionPolicy.currentDeviceIdentity(context)

        assertTrue(
            "CI acceptance must run on Android 15 (API 35) or Android 16 (API 36); sdk=${identity.sdkInt}",
            identity.sdkInt == 35 || identity.sdkInt == 36,
        )

        val emulatorHardware = identity.hardware.lowercase().let {
            it.contains("ranchu") || it.contains("goldfish")
        }
        val emulatorMarkers = listOf(identity.fingerprint, identity.model, identity.product)
            .map(String::lowercase)
            .count { marker ->
                marker.startsWith("generic") ||
                    marker.contains("sdk_gphone") ||
                    marker.contains("android sdk built for") ||
                    marker.contains("emulator")
            }
        assertTrue(
            "CI device must be a debuggable disposable Android SDK emulator; " +
                "hardware=${identity.hardware}, model=${identity.model}, sdk=${identity.sdkInt}, " +
                "debuggable=${identity.debuggable}, emulatorMarkers=$emulatorMarkers",
            identity.debuggable && emulatorHardware && emulatorMarkers >= 2,
        )

        if (identity.sdkInt == 35) {
            assertTrue(
                "Android 15 disposable emulator must satisfy the existing GoDa execution policy",
                MihonExecutionPolicy.isDisposableDebugEmulator(identity),
            )
            assertNull(
                MihonExecutionPolicy.blockReason(MihonExecutionPolicy.GODA_PACKAGE_NAME, identity),
            )
            Log.i(
                "MangaAcceptance",
                "GODA_DEVICE_POLICY_PASS sdk=35 third_party_executed=NO",
            )
        } else {
            // Android 16 is deliberately outside the one-time GoDa APK execution approval.
            // The API 36 acceptance suite uses the native in-app GoDa source, never the APK.
            assertTrue(
                "Android 16 must remain outside the GoDa APK execution allowlist",
                !MihonExecutionPolicy.isDisposableDebugEmulator(identity),
            )
            assertNotNull(
                "Android 16 must block GoDa APK execution",
                MihonExecutionPolicy.blockReason(MihonExecutionPolicy.GODA_PACKAGE_NAME, identity),
            )
            Log.i(
                "MangaAcceptance",
                "GODA_DEVICE_POLICY_BLOCK_PASS sdk=36 execution_blocked=YES third_party_executed=NO",
            )
        }
    }
}
