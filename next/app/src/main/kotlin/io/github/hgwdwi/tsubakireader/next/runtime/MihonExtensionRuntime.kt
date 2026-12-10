package io.github.hgwdwi.tsubakireader.next.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import io.github.hgwdwi.tsubakireader.next.source.PreparedMihonExtensionApk
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Installs verified extensions into the app-private .ext directory and loads them through
 * the Mihon source API. It never requests Android's global APK installer permission.
 */
class MihonExtensionRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val loader = MihonExtensionLoader(MihonInjektBridge(appContext))

    suspend fun installPreparedApk(prepared: PreparedMihonExtensionApk): List<MihonLoadResult> =
        withContext(Dispatchers.IO) {
            RUNTIME_LOCK.withLock {
            MihonExecutionPolicy.requireExecutionAllowed(prepared.packageName, appContext)
            MihonExtensionLoader.recoverPrivateExtensionBackups(appContext)
            require(prepared.file.isFile) { "已校验的 APK 文件不存在" }
            require(prepared.file.length() == prepared.sizeBytes) {
                "APK 文件大小在校验后发生变化"
            }
            require(MihonExtensionLoader.privateApkDigest(prepared.file).equals(prepared.sha256, ignoreCase = true)) {
                "APK SHA-256 在校验后发生变化，拒绝执行"
            }
            val packageInfo = appContext.packageManager.getPackageArchiveInfo(
                prepared.file.absolutePath,
                packageFlags
            ) ?: throw IllegalArgumentException("无法重新读取已校验的 APK")
            require(packageInfo.packageName == prepared.packageName) {
                "APK 包名在安装前发生变化"
            }
            require(packageInfo.versionName == prepared.versionName) {
                "APK 版本名称在校验后发生变化"
            }
            require(MihonExtensionLoader.isPackageAnExtensionStatic(packageInfo)) {
                "APK 不符合 Mihon 扩展清单"
            }
            val actualExtensionLib = MihonExtensionLoader.parseLibVersion(
                packageInfo.applicationInfo?.metaData?.get("tachiyomix.extensionLib"),
                packageInfo.versionName.orEmpty()
            )
            require(
                actualExtensionLib != null &&
                    abs(actualExtensionLib - prepared.extensionLib) < 0.0001 &&
                    MihonExtensionLoader.isSupportedLibVersion(actualExtensionLib)
            ) {
                "扩展 API 在校验后发生变化或不受支持"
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
            val hadPrevious = MihonExtensionLoader.isPrivateExtensionInstalled(appContext, prepared.packageName)
            require(
                MihonExtensionLoader.installPrivateExtensionFile(
                    appContext,
                    prepared.file,
                    expectedPackageName = prepared.packageName,
                    retainBackupUntilLoaded = true
                )
            ) {
                "扩展未能安全写入应用私有目录"
            }
            loader.invalidateExtension(prepared.packageName)
            try {
                val results = loader.loadExtensions(appContext, privateMode = true)
                val target = results.filterIsInstance<MihonLoadResult.Success>()
                    .firstOrNull { it.pkgName == prepared.packageName }
                check(target != null && target.catalogueSources.any { !it.isNovelSource }) {
                    results.filterIsInstance<MihonLoadResult.Error>()
                        .firstOrNull { it.pkgName == prepared.packageName }?.message
                        ?: "扩展没有可加载的漫画来源"
                }
                check(target.apkSha256.equals(prepared.sha256, ignoreCase = true)) {
                    "加载的扩展与已确认的 APK 不一致"
                }
                MihonExtensionLoader.finishPrivateExtensionUpgrade(appContext, prepared.packageName)
                results
            } catch (error: Throwable) {
                loader.invalidateExtension(prepared.packageName)
                try {
                    MihonExtensionLoader.rollbackPrivateExtension(appContext, prepared.packageName, hadPrevious)
                } catch (rollbackError: Throwable) {
                    error.addSuppressed(rollbackError)
                    throw IllegalStateException("扩展加载失败，回滚失败；保留备份以供恢复", error)
                }
                throw error
            }
            }
        }

    suspend fun reloadPrivateExtensions(): List<MihonLoadResult> =
        withContext(Dispatchers.IO) {
            RUNTIME_LOCK.withLock {
                MihonExtensionLoader.recoverPrivateExtensionBackups(appContext)
                loader.loadExtensions(appContext, privateMode = true)
            }
        }

    fun getInstalledPrivateExtensions(): List<MihonExtensionInfo> =
        loader.getInstalledExtensions(appContext, privateMode = true)

    suspend fun uninstallPrivateExtension(packageName: String): List<MihonLoadResult> =
        withContext(Dispatchers.IO) {
            RUNTIME_LOCK.withLock {
                MihonExtensionLoader.recoverPrivateExtensionBackups(appContext)
                MihonExtensionLoader.uninstallPrivateExtension(appContext, packageName)
                loader.invalidateExtension(packageName)
                loader.loadExtensions(appContext, privateMode = true)
            }
        }

    private companion object {
        val RUNTIME_LOCK = Mutex()

        @Suppress("DEPRECATION")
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
