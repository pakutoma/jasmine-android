package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.os.Build
import net.pakutoma.jasmine.BuildConfig
import net.pakutoma.jasmine.R

data class AppVersionDetails(
    val versionName: String,
    val versionCode: Long,
    val gitCommitHash: String,
) {
    val summaryText: String
        get() = versionName

    fun formatDetailText(context: Context): String = formatDetailText(
        versionNameLabel = context.getString(R.string.app_version_detail_version_name_label),
        versionCodeLabel = context.getString(R.string.app_version_detail_version_code_label),
        commitHashLabel = context.getString(R.string.app_version_detail_commit_hash_label),
    )

    fun formatDetailText(
        versionNameLabel: String,
        versionCodeLabel: String,
        commitHashLabel: String,
    ): String = listOf(
        "$versionNameLabel: $versionName",
        "$versionCodeLabel: $versionCode",
        "$commitHashLabel: $gitCommitHash",
    ).joinToString("\n")

    companion object {
        const val UNKNOWN_VALUE = "unknown"

        fun from(
            context: Context,
            gitCommitHash: String = BuildConfig.GIT_COMMIT_HASH,
        ): AppVersionDetails {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionName = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: UNKNOWN_VALUE
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
            val normalizedHash = gitCommitHash.trim().ifBlank { UNKNOWN_VALUE }
            return AppVersionDetails(
                versionName = versionName,
                versionCode = versionCode,
                gitCommitHash = normalizedHash,
            )
        }
    }
}
