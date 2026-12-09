package io.github.hgwdwi.tsubakireader.next.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import io.github.hgwdwi.tsubakireader.next.source.PreparedMihonExtensionApk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Installs verified extensions into the app-private .ext directory and loads them through
 * the Mihon source API. It never requests Android's global APK installer permission.
 */
class MihonExtensionRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val loader = MihonExtensionLoader(MihonInjektBridge(appContext))

    suspend fun installPreparedApk(prepared: PreparedMihonExtensionApk): List<MihonLoadResult> =
        withContext(Dispatchers.IO) {
            require(prepared.file.isFile) { "已校验的 APK 文件不存在" }
            val packageInfo = appContext.packageManager.getPackageArchiveInfo(
                prepared.file.absolutePath,
                packageFlags
            ) ?: throw IllegalArgumentException("无法重新读取已校验的 APK")
            require(packageInfo.packageName == prepared.packageName) {
                "APK 包名在安装前发生变化"
            }
            require(MihonExtensionLoader.isPackageAnExtensionStatic(packageInfo)) {
                "APK 不符合 Mihon 扩展清单"
            }
            require(
                MihonExtensionLoader.getSignatures(packageInfo).any {
                    it.equals(prepared.signingFingerprint, ignoreCase = true)
                }
            ) {
                "安装前二次签名校验失败"
            }
            require(
                PackageInfoCompat.getLongVersionCode(packageInfo) == prepared.versionCode
            ) {
                "安装前二次版本校验失败"
            }
            require(
                MihonExtensionLoader.installPrivateExtensionFile(
                    appContext,
                    prepared.file,
                    expectedPackageName = prepared.packageName
                )
            ) {
                "扩展未能安全写入应用私有目录"
            }
            loader.loadExtensions(appContext, privateMode = true)
        }

    suspend fun reloadPrivateExtensions(): List<MihonLoadResult> =
        loader.loadExtensions(appContext, privateMode = true)

    fun getInstalledPrivateExtensions(): List<MihonExtensionInfo> =
        loader.getInstalledExtensions(appContext, privateMode = true)

    fun uninstallPrivateExtension(packageName: String) {
        MihonExtensionLoader.uninstallPrivateExtension(appContext, packageName)
    }

    @Suppress("DEPRECATION")
    private companion object {
        val packageFlags: Int
            get() = PackageManager.GET_META_DATA or
                PackageManager.GET_CONFIGURATIONS or
                PackageManager.GET_SIGNATURES or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    0
                }
    }
}
