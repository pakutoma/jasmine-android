package net.pakutoma.jasmine.setting_activity.ui.setting

import net.pakutoma.jasmine.R
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class DisplayPreferenceFragment : CommonPreferenceFragment() {
    override val preferencesXmlRes: Int = R.xml.pref_display
}

@AndroidEntryPoint
class InputPreferenceFragment : CommonPreferenceFragment() {
    override val preferencesXmlRes: Int = R.xml.pref_input
}

@AndroidEntryPoint
class ConversionPreferenceFragment : CommonPreferenceFragment() {
    override val preferencesXmlRes: Int = R.xml.pref_conversion
}

@AndroidEntryPoint
class AdvancedPreferenceFragment : CommonPreferenceFragment() {
    override val preferencesXmlRes: Int = R.xml.pref_advanced
}

@AndroidEntryPoint
class AboutPreferenceFragment : CommonPreferenceFragment() {
    override val preferencesXmlRes: Int = R.xml.pref_about
}
