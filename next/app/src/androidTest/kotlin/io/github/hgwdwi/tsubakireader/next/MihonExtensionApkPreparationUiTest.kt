package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExecutionPolicy
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionRuntime
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Downloads the official GoDa APK and verifies its package, version, API and repository signer.
 * It opens and cancels the in-app execution confirmation: no third-party code is executed.
 */
@RunWith(AndroidJUnit4::class)
class MihonExtensionApkPreparationUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun officialGoDaApkIsPreparedAndVerifiedButNeverInstalledOrExecuted() {
        val context = composeRule.activity.applicationContext
        val packageName = MihonExecutionPolicy.GODA_PACKAGE_NAME
        val runtime = MihonExtensionRuntime(context)
        val privateApk = File(context.filesDir, "exts/$packageName.ext")
        val stagingDir = File(context.cacheDir, "mihon-extension-staging")
        val mainList = composeRule.onNodeWithTag("main-list")

        assertFalse("Test must start without a private GoDa APK", privateApk.exists())
        assertTrue(
            "Test must start without GoDa in the private extension registry",
            runtime.getInstalledPrivateExtensions().none { it.pkgName == packageName }
        )

        try {
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithText("书架")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("navigation-tab-browse").performClick()
            mainList.performScrollToNode(hasTestTag("browse-section-extensions"))
            composeRule.onNodeWithTag("browse-section-extensions").performClick()

            mainList.performScrollToNode(hasTestTag("extension-runtime-status"))
            composeRule.waitUntil(30_000) {
                tagText("extension-runtime-status").contains("未发现已安装")
            }

            mainList.performScrollToNode(hasTestTag("extension-catalog-load"))
            composeRule.onNodeWithTag("extension-catalog-load").performClick()
            composeRule.waitUntil(90_000) {
                val status = tagText("extension-catalog-status")
                status.contains("个扩展条目") ||
                    (status.isNotBlank() && status != "尚未加载 Mihon 扩展仓库" &&
                        !status.contains("正在读取"))
            }
            val catalogStatus = tagText("extension-catalog-status")
            assertTrue("Keiyoushi catalogue load failed: $catalogStatus",
                catalogStatus.contains("个扩展条目"))
            mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag("extension-catalog-query")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            mainList.performScrollToNode(hasTestTag("extension-catalog-query"))
            composeRule.onNodeWithTag("extension-catalog-query").performTextInput(packageName)

            val itemTag = "extension-catalog-item-$packageName"
            val downloadTag = "extension-download-$packageName"
            mainList.performScrollToNode(hasTestTag(itemTag))
            composeRule.waitUntil(30_000) {
                composeRule.onAllNodesWithTag(itemTag).fetchSemanticsNodes().isNotEmpty()
            }
            mainList.performScrollToNode(hasTestTag(downloadTag))
            composeRule.onNodeWithTag(downloadTag).performClick()

            mainList.performScrollToNode(hasTestTag("extension-apk-status"))
            composeRule.waitUntil(120_000) {
                tagText("extension-apk-status").contains("校验通过（尚未执行）")
            }

            val status = tagText("extension-apk-status")
            assertTrue("APK status must identify the exact package", status.contains(packageName))
            assertTrue("APK status must include a SHA-256 digest", status.contains("SHA-256 "))
            val digest = Regex("SHA-256 ([0-9a-f]{64})")
                .find(status)?.groupValues?.get(1)
                ?: throw AssertionError("No full SHA-256 in APK status: $status")

            val preparedFiles = stagingDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("$packageName-") && it.extension == "apk" }
                .orEmpty()
            assertEquals("Exactly one verified APK should be staged", 1, preparedFiles.size)
            assertTrue(
                "Partial download must be removed after successful verification",
                stagingDir.listFiles().orEmpty().none {
                    it.name.startsWith("$packageName-") && it.extension == "part"
                }
            )
            val prepared = preparedFiles.single()
            assertTrue("Verified APK file is empty", prepared.length() > 0L)
            assertEquals("Displayed SHA-256 must match staged APK bytes", digest, sha256(prepared))

            val versionCode = prepared.name
                .removePrefix("$packageName-")
                .removeSuffix(".apk")
                .toLongOrNull()
            assertTrue("Staged APK filename must include its version code", (versionCode ?: 0L) > 0L)

            val installTag = "extension-install-$packageName"
            mainList.performScrollToNode(hasTestTag(installTag))
            composeRule.onNodeWithTag(installTag).assertIsEnabled().performClick()

            val detailsTag = "extension-install-confirmation-details"
            val confirmTag = "extension-install-confirm-$packageName"
            val cancelTag = "extension-install-cancel-$packageName"
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag(detailsTag).fetchSemanticsNodes().isNotEmpty()
            }
            val confirmation = tagText(detailsTag)
            assertTrue("Confirmation must identify the exact package", confirmation.contains(packageName))
            assertTrue("Confirmation must identify version 1.6.40", confirmation.contains("1.6.40"))
            assertTrue("Confirmation must identify version code 106040", confirmation.contains("106040"))
            assertTrue("Confirmation must identify extension API 1.6", confirmation.contains("API：1.6"))
            assertTrue("Confirmation must display the pinned repository signer", confirmation.contains(
                "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
            ))
            assertTrue("Confirmation must display the complete APK SHA-256", confirmation.contains(digest))
            assertTrue("Confirmation must warn that third-party code runs in-process", confirmation.contains("第三方代码"))
            composeRule.onNodeWithTag(confirmTag).assertIsEnabled()
            // Cancel the consent dialog. Never press the button that loads third-party code.
            composeRule.onNodeWithTag(cancelTag).performClick()
            composeRule.waitUntil(15_000) {
                composeRule.onAllNodesWithTag(detailsTag).fetchSemanticsNodes().isEmpty()
            }

            assertTrue("Cancelling consent must keep the verified APK staged for a later review", prepared.exists())
            assertFalse("Preparation must not write an executable private extension", privateApk.exists())
            assertTrue(
                "Preparation must not register a loaded GoDa extension",
                runtime.getInstalledPrivateExtensions().none { it.pkgName == packageName }
            )
            assertFalse(
                "Runtime status must not report extension execution",
                tagText("extension-runtime-status").contains("安装并加载成功")
            )

            Log.i(
                "MangaAcceptance",
                "LIVE_MIHON_APK_PREPARE_PASS package=$packageName versionCode=$versionCode " +
                    "sha256=$digest third_party_executed=NO"
            )
            Log.i(
                "MangaAcceptance",
                "LIVE_MIHON_INSTALL_CONFIRM_CANCEL_PASS package=$packageName " +
                    "sha256=$digest third_party_executed=NO"
            )
        } finally {
            stagingDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("$packageName-") }
                ?.forEach { it.delete() }
            assertFalse("Private GoDa APK must remain absent", privateApk.exists())
            assertTrue(
                "No GoDa APK may remain in the private extension registry",
                runtime.getInstalledPrivateExtensions().none { it.pkgName == packageName }
            )
        }
    }

    private fun tagText(tag: String): String {
        val nodes = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes()
        if (nodes.isEmpty()) return ""
        return nodes.joinToString(" ") { node ->
            node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }
}
