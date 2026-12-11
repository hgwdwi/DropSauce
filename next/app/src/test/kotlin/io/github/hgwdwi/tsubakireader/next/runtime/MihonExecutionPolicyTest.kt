package io.github.hgwdwi.tsubakireader.next.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonExecutionPolicyTest {
    private val disposableEmulator = MihonDeviceIdentity(
        hardware = "ranchu",
        fingerprint = "google/sdk_gphone64_x86_64/emu64x:15/AP3A.241105.008/1234567:userdebug/dev-keys",
        model = "sdk_gphone64_x86_64",
        product = "sdk_gphone64_x86_64",
        sdkInt = 35,
        debuggable = true,
    )

    private val physicalIqooDebugBuild = MihonDeviceIdentity(
        hardware = "qcom",
        fingerprint = "iQOO/PD2307/PD2307:16/BP1A.250905.003/1234567:user/release-keys",
        model = "iQOO Neo9",
        product = "PD2307",
        sdkInt = 36,
        debuggable = true,
    )

    @Test
    fun `GoDa is allowed only on a debuggable disposable SDK emulator`() {
        assertTrue(MihonExecutionPolicy.isDisposableDebugEmulator(disposableEmulator))
        assertNull(
            MihonExecutionPolicy.blockReason(
                MihonExecutionPolicy.GODA_PACKAGE_NAME,
                disposableEmulator,
            ),
        )
    }

    @Test
    fun `GoDa is blocked on physical devices even when app is debuggable`() {
        assertFalse(MihonExecutionPolicy.isDisposableDebugEmulator(physicalIqooDebugBuild))
        assertEquals(
            MihonExecutionPolicy.GODA_PHYSICAL_DEVICE_BLOCK_REASON,
            MihonExecutionPolicy.blockReason(
                MihonExecutionPolicy.GODA_PACKAGE_NAME,
                physicalIqooDebugBuild,
            ),
        )
    }


    @Test
    fun `GoDa is blocked on SDK emulators that are not Android 15`() {
        val android16Emulator = disposableEmulator.copy(sdkInt = 36)
        assertFalse(MihonExecutionPolicy.isDisposableDebugEmulator(android16Emulator))
        assertEquals(
            MihonExecutionPolicy.GODA_PHYSICAL_DEVICE_BLOCK_REASON,
            MihonExecutionPolicy.blockReason(
                MihonExecutionPolicy.GODA_PACKAGE_NAME,
                android16Emulator,
            ),
        )
    }

    @Test
    fun `GoDa is blocked in non debuggable builds even on emulator hardware`() {
        val releaseEmulator = disposableEmulator.copy(debuggable = false)
        assertFalse(MihonExecutionPolicy.isDisposableDebugEmulator(releaseEmulator))
        assertEquals(
            MihonExecutionPolicy.GODA_PHYSICAL_DEVICE_BLOCK_REASON,
            MihonExecutionPolicy.blockReason(
                MihonExecutionPolicy.GODA_PACKAGE_NAME,
                releaseEmulator,
            ),
        )
    }

    @Test
    fun `emulator markers without ranchu or goldfish hardware are insufficient`() {
        val spoofed = disposableEmulator.copy(hardware = "qcom")
        assertFalse(MihonExecutionPolicy.isDisposableDebugEmulator(spoofed))
    }

    @Test
    fun `other Mihon extensions keep their existing execution policy`() {
        assertNull(
            MihonExecutionPolicy.blockReason(
                "eu.kanade.tachiyomi.extension.zh.example",
                physicalIqooDebugBuild,
            ),
        )
    }
}
