package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppVersionDetailsTest {

    @Test
    fun summaryTextContainsOnlyVersionName() {
        val details = AppVersionDetails(
            versionName = "1.2.3",
            versionCode = 45L,
            gitCommitHash = "abc1234",
        )

        assertEquals("1.2.3", details.summaryText)
        assertFalse(details.summaryText.contains("version"))
        assertFalse(details.summaryText.contains("45"))
        assertFalse(details.summaryText.contains("abc1234"))
    }

    @Test
    fun detailTextIncludesVersionNameVersionCodeAndCommitHash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val details = AppVersionDetails(
            versionName = "1.2.3",
            versionCode = 45L,
            gitCommitHash = "abc1234",
        )

        val detailText = details.formatDetailText(context)

        assertTrue(detailText.contains("1.2.3"))
        assertTrue(detailText.contains("45"))
        assertTrue(detailText.contains("abc1234"))
    }

    @Test
    fun buildConfigEmbedsNonBlankGitCommitHashAndFromContextResolvesValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertTrue(BuildConfig.GIT_COMMIT_HASH.isNotBlank())
        val details = AppVersionDetails.from(context)
        assertEquals(BuildConfig.VERSION_NAME, details.summaryText)
        assertEquals(BuildConfig.VERSION_CODE.toLong(), details.versionCode)
        assertEquals(BuildConfig.GIT_COMMIT_HASH, details.gitCommitHash)
    }

    @Test
    fun blankCommitHashFallsBackToUnknown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val details = AppVersionDetails.from(context, gitCommitHash = "   ")

        assertEquals(AppVersionDetails.UNKNOWN_VALUE, details.gitCommitHash)
    }
}
