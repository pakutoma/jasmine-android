package net.pakutoma.jasmine.setting_activity.ui.model_download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialSetupFlowPolicyTest {

    @Test
    fun keyboardDisabledAlwaysRoutesToEnableKeyboard() {
        assertEquals(
            InitialSetupDestination.ENABLE_KEYBOARD,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = false,
                hasCompletedInitialModelSetup = false,
                isModelInstalled = false,
            ),
        )
        assertEquals(
            InitialSetupDestination.ENABLE_KEYBOARD,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = false,
                hasCompletedInitialModelSetup = true,
                isModelInstalled = true,
            ),
        )
    }

    @Test
    fun keyboardEnabledWithoutModelOrCompletionRoutesToModelDownload() {
        assertEquals(
            InitialSetupDestination.MODEL_DOWNLOAD,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = false,
                isModelInstalled = false,
            ),
        )
        assertFalse(
            InitialSetupFlowPolicy.shouldAutoMarkModelSetupCompleted(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = false,
                isModelInstalled = false,
            ),
        )
    }

    @Test
    fun keyboardEnabledAfterSkipRoutesToSettingHome() {
        assertEquals(
            InitialSetupDestination.SETTING_HOME,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = true,
                isModelInstalled = false,
            ),
        )
        assertFalse(
            InitialSetupFlowPolicy.shouldAutoMarkModelSetupCompleted(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = true,
                isModelInstalled = false,
            ),
        )
    }

    @Test
    fun keyboardEnabledWithPreinstalledModelRoutesToHomeAndAutoMarksComplete() {
        assertEquals(
            InitialSetupDestination.SETTING_HOME,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = false,
                isModelInstalled = true,
            ),
        )
        assertTrue(
            InitialSetupFlowPolicy.shouldAutoMarkModelSetupCompleted(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = false,
                isModelInstalled = true,
            ),
        )
    }

    @Test
    fun keyboardEnabledAfterCompletedWithModelRoutesToHomeWithoutRemarking() {
        assertEquals(
            InitialSetupDestination.SETTING_HOME,
            InitialSetupFlowPolicy.resolveDestination(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = true,
                isModelInstalled = true,
            ),
        )
        assertFalse(
            InitialSetupFlowPolicy.shouldAutoMarkModelSetupCompleted(
                isKeyboardEnabled = true,
                hasCompletedInitialModelSetup = true,
                isModelInstalled = true,
            ),
        )
    }
}
