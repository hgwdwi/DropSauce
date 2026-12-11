package io.github.hgwdwi.tsubakireader.next.runtime

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build

/**
 * Runtime execution boundary for the one-time GoDa acceptance.
 *
 * APK download and static inspection may happen anywhere, but the GoDa package may only be
 * instantiated by a debuggable app running on a disposable Android SDK emulator. The package
 * check is intentionally exact so other Mihon extensions retain their existing consent flow.
 */
internal data class MihonDeviceIdentity(
    val hardware: String,
    val fingerprint: String,
    val model: String,
    val product: String,
    val sdkInt: Int,
    val debuggable: Boolean,
)

internal object MihonExecutionPolicy {
    const val GODA_PACKAGE_NAME = "eu.kanade.tachiyomi.extension.zh.baozimhorg"

    const val GODA_PHYSICAL_DEVICE_BLOCK_REASON =
        "GoDa 扩展仅获准在一次性 Android SDK 模拟器中执行；当前设备不是可确认的调试模拟器，已阻止运行。"

    fun currentDeviceIdentity(context: Context): MihonDeviceIdentity =
        MihonDeviceIdentity(
            hardware = Build.HARDWARE.orEmpty(),
            fingerprint = Build.FINGERPRINT.orEmpty(),
            model = Build.MODEL.orEmpty(),
            product = Build.PRODUCT.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        )

    fun isDisposableDebugEmulator(identity: MihonDeviceIdentity): Boolean {
        val hardware = identity.hardware.lowercase()
        val emulatorHardware = hardware.contains("ranchu") || hardware.contains("goldfish")
        if (identity.sdkInt != 35 || !emulatorHardware || !identity.debuggable) return false

        val markers = listOf(identity.fingerprint, identity.model, identity.product)
            .map(String::lowercase)
            .count { marker ->
                marker.startsWith("generic") ||
                    marker.contains("sdk_gphone") ||
                    marker.contains("android sdk built for") ||
                    marker.contains("emulator")
            }
        return markers >= 2
    }

    fun blockReason(packageName: String, identity: MihonDeviceIdentity): String? {
        if (packageName != GODA_PACKAGE_NAME) return null
        return if (isDisposableDebugEmulator(identity)) null else GODA_PHYSICAL_DEVICE_BLOCK_REASON
    }

    fun requireExecutionAllowed(packageName: String, context: Context) {
        val reason = blockReason(packageName, currentDeviceIdentity(context))
        if (reason != null) throw IllegalStateException(reason)
    }

    fun requireDisposableDebugEmulator(context: Context) {
        check(isDisposableDebugEmulator(currentDeviceIdentity(context))) {
            "GoDa live acceptance requires a debuggable app on a disposable Android SDK emulator"
        }
    }
}
