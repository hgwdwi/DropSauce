package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExecutionPolicy
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Confirms the CI AVD is recognized without installing or executing any third-party extension. */
@RunWith(AndroidJUnit4::class)
class MihonExecutionPolicyDeviceTest {
    @Test
    fun sdkEmulatorMeetsTheGoDaExecutionBoundaryWithoutRunningGoDa() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identity = MihonExecutionPolicy.currentDeviceIdentity(context)

        assertTrue("GoDa live acceptance is restricted to Android 15 (API 35)", android.os.Build.VERSION.SDK_INT == 35)
        assertTrue(
            "CI device must be a debuggable disposable Android 15 SDK emulator; " +
                "hardware=${identity.hardware}, model=${identity.model}, sdk=${identity.sdkInt}, debuggable=${identity.debuggable}",
            MihonExecutionPolicy.isDisposableDebugEmulator(identity),
        )
        assertNull(
            MihonExecutionPolicy.blockReason(MihonExecutionPolicy.GODA_PACKAGE_NAME, identity),
        )
        Log.i(
            "MangaAcceptance",
            "GODA_DEVICE_POLICY_PASS hardware=${identity.hardware} model=${identity.model} " +
                "sdk=${identity.sdkInt} debuggable=${identity.debuggable} third_party_executed=NO",
        )
    }
}
