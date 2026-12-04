package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.os.bundleOf
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelDownloadManager
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelStorage
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelVariant
import net.pakutoma.jasmine.ime_service.ImePreferencesSnapshot
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.model_download.ModelDownloadFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JasmineConversionPreferenceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun jasmineConversionEnableDefaultsToTrueAndPersistsToSnapshot() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)

        assertTrue(AppPreference.jasmine_conversion_enable_preference)
        assertTrue(ImePreferencesSnapshot.from(AppPreference).jasmineConversionEnabled)

        AppPreference.jasmine_conversion_enable_preference = false

        assertFalse(
            preferences.getBoolean(AppPreference.JASMINE_CONVERSION_ENABLE_KEY, true)
        )
        assertFalse(AppPreference.jasmine_conversion_enable_preference)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).jasmineConversionEnabled)
    }

    @Test
    fun jasminePredictionEnableDefaultsToTrueAndPersistsToSnapshot() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)

        assertTrue(AppPreference.jasmine_prediction_enable_preference)
        assertTrue(ImePreferencesSnapshot.from(AppPreference).jasminePredictionEnabled)

        AppPreference.jasmine_prediction_enable_preference = false

        assertFalse(
            preferences.getBoolean(AppPreference.JASMINE_PREDICTION_ENABLE_KEY, true)
        )
        assertFalse(AppPreference.jasmine_prediction_enable_preference)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).jasminePredictionEnabled)
    }

    @Test
    fun jasminePredictionPreferenceIsPlacedDirectlyBelowJasmineConversion() {
        val manager = PreferenceManager(context)
        val conversion = manager.inflateFromResource(context, R.xml.pref_conversion, null)
        val jasmineCategory = conversion.getPreference(0) as androidx.preference.PreferenceCategory

        val keys = (0 until jasmineCategory.preferenceCount).map { jasmineCategory.getPreference(it).key }
        assertEquals(
            listOf(
                AppPreference.JASMINE_CONVERSION_ENABLE_KEY,
                AppPreference.JASMINE_PREDICTION_ENABLE_KEY,
                "jasmine_model_status_preference",
            ),
            keys,
        )
        val predictionToggle = jasmineCategory.findPreference<SwitchPreferenceCompat>(
            AppPreference.JASMINE_PREDICTION_ENABLE_KEY
        )
        assertNotNull(predictionToggle)
        assertTrue(predictionToggle!!.isChecked)
    }

    @Test
    fun settingCardEditorDisablesJasminePredictionUnlessModelReadyAndConversionEnabled() {
        val controller = SettingCardEditorController(context)
        val target = SettingDestinationType.SwitchPreference(
            preferenceKey = AppPreference.JASMINE_PREDICTION_ENABLE_KEY,
            defaultValue = true,
            destinationId = R.id.conversionPreferenceFragment,
        )
        val modelDir = JasmineModelStorage.modelDir(context)
        modelDir.deleteRecursively()

        try {
            // モデル未導入時はグレーアウト（無効）
            assertFalse(controller.isJasminePredictionAvailable())
            assertFalse(controller.isSwitchEnabled(target))
            assertFalse(controller.readSwitchPreference(target))

            // モデル導入済みでも Jasmine 変換 OFF ならグレーアウト（無効）
            modelDir.mkdirs()
            File(modelDir, "meta.txt").writeText("V=1\n")
            File(modelDir, "model.txt").writeText("tree\n")
            AppPreference.jasmine_conversion_enable_preference = false
            assertFalse(controller.isJasminePredictionAvailable())
            assertFalse(controller.isSwitchEnabled(target))
            assertFalse(controller.readSwitchPreference(target))

            // モデル導入済みかつ Jasmine 変換 ON なら操作可能かつ初期値 ON
            AppPreference.jasmine_conversion_enable_preference = true
            assertTrue(controller.isJasminePredictionAvailable())
            assertTrue(controller.isSwitchEnabled(target))
            assertTrue(controller.readSwitchPreference(target))

            AppPreference.jasmine_prediction_enable_preference = false
            assertTrue(controller.isSwitchEnabled(target))
            assertFalse(controller.readSwitchPreference(target))
        } finally {
            modelDir.deleteRecursively()
        }
    }

    @Test
    fun searchIndexMapsJasminePredictionToggleUnderConversionCategory() {
        val searchable = SettingSearchIndex.searchable(context)
        val destination = searchable.first { it.key == AppPreference.JASMINE_PREDICTION_ENABLE_KEY }

        assertEquals(SettingCategory.CONVERSION, destination.category)
        assertTrue(destination.destination is SettingDestinationType.SwitchPreference)
        assertTrue((destination.destination as SettingDestinationType.SwitchPreference).defaultValue)

        val searchResults = SettingSearchIndex.search(
            context = context,
            destinations = searchable,
            query = "予測変換",
        )
        assertTrue(searchResults.any { it.key == AppPreference.JASMINE_PREDICTION_ENABLE_KEY })
    }

    @Test
    fun settingSearchRebindsJasminePredictionRowInBothDirectionsWhenParentToggled() {
        val modelDir = JasmineModelStorage.modelDir(context)
        modelDir.deleteRecursively()
        modelDir.mkdirs()
        File(modelDir, "meta.txt").writeText("V=1\n")
        File(modelDir, "model.txt").writeText("tree\n")
        AppPreference.jasmine_conversion_enable_preference = true
        AppPreference.jasmine_prediction_enable_preference = true

        try {
            val activityController = Robolectric.buildActivity(AppCompatActivity::class.java)
            val activity = activityController.get()
            activity.setTheme(R.style.Theme_MarkdownKeyboard)
            activityController.setup()

            val fragment = SettingSearchFragment()
            activity.supportFragmentManager.beginTransaction()
                .add(android.R.id.content, fragment)
                .commitNow()

            val root = fragment.requireView()
            val searchInput = root.findViewById<EditText>(R.id.setting_search_input)
            val recyclerView = root.findViewById<RecyclerView>(R.id.setting_search_result_recycler_view)
            val adapter = recyclerView.adapter as SettingSearchAdapter

            fun flushAndLayout() {
                shadowOf(activity.mainLooper).idle()
                recyclerView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                )
                recyclerView.layout(0, 0, 1080, 1920)
                shadowOf(activity.mainLooper).idle()
            }

            fun viewHolderForKey(key: String): RecyclerView.ViewHolder {
                val index = adapter.currentList.indexOfFirst { it.key == key }
                assertTrue("Expected key $key in search results", index >= 0)
                return checkNotNull(recyclerView.findViewHolderForAdapterPosition(index)) {
                    "Missing ViewHolder at index $index for $key"
                }
            }

            searchInput.setText("Jasmine")
            flushAndLayout()

            val enabledText = context.getString(
                R.string.setting_home_current_value,
                context.getString(R.string.setting_status_enabled),
            )
            val disabledText = context.getString(
                R.string.setting_home_current_value,
                context.getString(R.string.setting_status_disabled),
            )

            // 初期状態: 親・子ともに有効表示
            run {
                val childView = viewHolderForKey(AppPreference.JASMINE_PREDICTION_ENABLE_KEY).itemView
                val childSwitch = childView.findViewById<SwitchCompat>(R.id.setting_search_result_switch)
                val childArrow = childView.findViewById<View>(R.id.setting_search_result_arrow)
                val childValue = childView.findViewById<TextView>(R.id.setting_search_result_value)
                assertEquals(1f, childView.alpha, 0.001f)
                assertTrue(childSwitch.isEnabled)
                assertTrue(childSwitch.isChecked)
                assertEquals(View.GONE, childArrow.visibility)
                assertEquals(enabledText, childValue.text.toString())
            }

            // 親スイッチ ON -> OFF: 同じ検索画面のまま子行がグレーアウト表示へ再描画される
            viewHolderForKey(AppPreference.JASMINE_CONVERSION_ENABLE_KEY).itemView.performClick()
            flushAndLayout()
            assertFalse(AppPreference.jasmine_conversion_enable_preference)
            run {
                val childView = viewHolderForKey(AppPreference.JASMINE_PREDICTION_ENABLE_KEY).itemView
                val childSwitch = childView.findViewById<SwitchCompat>(R.id.setting_search_result_switch)
                val childArrow = childView.findViewById<View>(R.id.setting_search_result_arrow)
                val childValue = childView.findViewById<TextView>(R.id.setting_search_result_value)
                assertEquals(0.6f, childView.alpha, 0.001f)
                assertFalse(childSwitch.isEnabled)
                assertFalse(childSwitch.isChecked)
                assertEquals(View.VISIBLE, childArrow.visibility)
                assertEquals(disabledText, childValue.text.toString())
            }

            // 親スイッチ OFF -> ON: 同じ検索画面のまま子行が有効表示へ再描画される
            viewHolderForKey(AppPreference.JASMINE_CONVERSION_ENABLE_KEY).itemView.performClick()
            flushAndLayout()
            assertTrue(AppPreference.jasmine_conversion_enable_preference)
            run {
                val childView = viewHolderForKey(AppPreference.JASMINE_PREDICTION_ENABLE_KEY).itemView
                val childSwitch = childView.findViewById<SwitchCompat>(R.id.setting_search_result_switch)
                val childArrow = childView.findViewById<View>(R.id.setting_search_result_arrow)
                val childValue = childView.findViewById<TextView>(R.id.setting_search_result_value)
                assertEquals(1f, childView.alpha, 0.001f)
                assertTrue(childSwitch.isEnabled)
                assertTrue(childSwitch.isChecked)
                assertEquals(View.GONE, childArrow.visibility)
                assertEquals(enabledText, childValue.text.toString())
            }
        } finally {
            modelDir.deleteRecursively()
        }
    }

    @Test
    fun conversionScreenContainsJasmineModelAndHentaiganaWithoutClipboardSettings() {
        val manager = PreferenceManager(context)
        val conversion = manager.inflateFromResource(context, R.xml.pref_conversion, null)
        val about = manager.inflateFromResource(context, R.xml.pref_about, null)
        val advanced = manager.inflateFromResource(context, R.xml.pref_advanced, null)

        val jasmineToggle = conversion.findPreference<SwitchPreferenceCompat>(
            AppPreference.JASMINE_CONVERSION_ENABLE_KEY
        )
        assertNotNull(jasmineToggle)
        assertTrue(jasmineToggle!!.isChecked)
        assertNotNull(conversion.findPreference("jasmine_model_status_preference"))
        assertNull(about.findPreference("jasmine_model_status_preference"))

        val hentaiganaToggle = conversion.findPreference<SwitchPreferenceCompat>(
            AppPreference.HENTAIGANA_CANDIDATE_ENABLE_KEY
        )
        assertNotNull(hentaiganaToggle)
        assertFalse(hentaiganaToggle!!.isChecked)
        assertNull(advanced.findPreference(AppPreference.HENTAIGANA_CANDIDATE_ENABLE_KEY))
        assertNull(advanced.findPreference("suppress_hentaigana_candidates_preference"))

        assertNull(conversion.findPreference("clipboard_preview_enable_preference"))
        assertNull(conversion.findPreference("clipboard_preview_tap_delete_preference"))
    }

    @Test
    fun searchIndexMapsJasmineConversionToggleUnderConversionCategory() {
        val destination = SettingSearchIndex.searchable(context)
            .first { it.key == AppPreference.JASMINE_CONVERSION_ENABLE_KEY }

        assertEquals(SettingCategory.CONVERSION, destination.category)
        assertTrue(destination.destination is SettingDestinationType.SwitchPreference)
        assertTrue((destination.destination as SettingDestinationType.SwitchPreference).defaultValue)
    }

    @Test
    fun modelInstallCompletedPreservesExplicitOffWhenNotRequestedToEnable() {
        val manager = JasmineModelDownloadManager(context, AppPreference)
        AppPreference.jasmine_conversion_enable_preference = false
        val beforeGeneration = AppPreference.jasmine_model_generation

        manager.onModelInstallCompleted(
            variantId = JasmineModelVariant.PACK_5GB.id,
            enableConversionOnComplete = false,
        )

        assertFalse(AppPreference.jasmine_conversion_enable_preference)
        assertEquals(JasmineModelVariant.PACK_5GB.id, AppPreference.jasmine_model_installed_variant_id)
        assertTrue(AppPreference.initial_model_setup_completed)
        assertEquals(beforeGeneration + 1L, AppPreference.jasmine_model_generation)
    }

    @Test
    fun modelInstallCompletedPreservesOnWhenAlreadyEnabled() {
        val manager = JasmineModelDownloadManager(context, AppPreference)
        AppPreference.jasmine_conversion_enable_preference = true

        manager.onModelInstallCompleted(
            variantId = JasmineModelVariant.PACK_1GB.id,
            enableConversionOnComplete = false,
        )

        assertTrue(AppPreference.jasmine_conversion_enable_preference)
        assertEquals(JasmineModelVariant.PACK_1GB.id, AppPreference.jasmine_model_installed_variant_id)
    }

    @Test
    fun modelInstallCompletedEnablesConversionWhenExplicitlyRequested() {
        val manager = JasmineModelDownloadManager(context, AppPreference)
        AppPreference.jasmine_conversion_enable_preference = false

        manager.onModelInstallCompleted(
            variantId = JasmineModelVariant.PACK_1GB.id,
            enableConversionOnComplete = true,
        )

        assertTrue(AppPreference.jasmine_conversion_enable_preference)
        assertEquals(JasmineModelVariant.PACK_1GB.id, AppPreference.jasmine_model_installed_variant_id)
    }

    @Test
    fun modelDownloadFragmentEnablesConversionOnlyForInitialSetupOrToggleOnNavigation() {
        assertFalse(ModelDownloadFragment.shouldEnableConversionOnComplete(null))
        assertFalse(ModelDownloadFragment.shouldEnableConversionOnComplete(bundleOf()))
        assertTrue(
            ModelDownloadFragment.shouldEnableConversionOnComplete(
                bundleOf(ModelDownloadFragment.ARG_IS_INITIAL_SETUP to true)
            )
        )
        assertTrue(
            ModelDownloadFragment.shouldEnableConversionOnComplete(
                bundleOf(ModelDownloadFragment.ARG_ENABLE_CONVERSION_ON_COMPLETE to true)
            )
        )
    }

    @Test
    fun toggleOnNavigationPassesEnableConversionOnCompleteArgument() {
        val commonPrefSource = mainFile(
            "java/net/pakutoma/jasmine/setting_activity/ui/setting/CommonPreferenceFragment.kt"
        ).readText()
        val searchSource = mainFile(
            "java/net/pakutoma/jasmine/setting_activity/ui/setting/SettingSearchFragment.kt"
        ).readText()

        assertTrue(
            commonPrefSource.contains(
                "bundleOf(ModelDownloadFragment.ARG_ENABLE_CONVERSION_ON_COMPLETE to true)"
            )
        )
        assertTrue(
            searchSource.contains(
                "bundleOf(ModelDownloadFragment.ARG_ENABLE_CONVERSION_ON_COMPLETE to true)"
            )
        )
    }

    private fun mainFile(path: String): File {
        val moduleFile = File("src/main/$path")
        return if (moduleFile.exists()) moduleFile else File("app/src/main/$path")
    }
}
