package org.koitharu.kotatsu.core.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InitialAppLocaleTest {
    @Test fun freshLegacyInstallDefaultsToChinese() = assertEquals("zh-CN", initialAppLocaleTag(null, null))
    @Test fun freshModernInstallDefaultsToChinese() = assertEquals("zh-CN", initialAppLocaleTag(null, ""))
    @Test fun platformLanguageIsPreserved() = assertEquals("ja-JP", initialAppLocaleTag(null, "ja-JP"))
    @Test fun explicitSystemLanguageIsPreserved() = assertNull(initialAppLocaleTag("", ""))
    @Test fun savedLanguageIsPreserved() = assertNull(initialAppLocaleTag("en-US", ""))
}
