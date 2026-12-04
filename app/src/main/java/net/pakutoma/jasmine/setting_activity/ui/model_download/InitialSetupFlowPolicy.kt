package net.pakutoma.jasmine.setting_activity.ui.model_download

enum class InitialSetupDestination {
    ENABLE_KEYBOARD,
    MODEL_DOWNLOAD,
    SETTING_HOME,
}

/**
 * アプリ起動時およびキーボード有効化完了時の初回設定遷移を判定する純粋ポリシー。
 *
 * 1. IME が未有効ならキーボード有効化画面 ([InitialSetupDestination.ENABLE_KEYBOARD])
 * 2. IME が有効で、初回モデル設定が未完了かつモデル未配置ならモデルダウンロード画面 ([InitialSetupDestination.MODEL_DOWNLOAD])
 * 3. それ以外は設定ホーム ([InitialSetupDestination.SETTING_HOME])
 */
object InitialSetupFlowPolicy {

    fun resolveDestination(
        isKeyboardEnabled: Boolean,
        hasCompletedInitialModelSetup: Boolean,
        isModelInstalled: Boolean,
    ): InitialSetupDestination = when {
        !isKeyboardEnabled -> InitialSetupDestination.ENABLE_KEYBOARD
        !hasCompletedInitialModelSetup && !isModelInstalled -> InitialSetupDestination.MODEL_DOWNLOAD
        else -> InitialSetupDestination.SETTING_HOME
    }

    /**
     * adb 等で事前にモデルが配置されている場合、初回モデル設定を完了扱いにしてよいか判定する。
     */
    fun shouldAutoMarkModelSetupCompleted(
        isKeyboardEnabled: Boolean,
        hasCompletedInitialModelSetup: Boolean,
        isModelInstalled: Boolean,
    ): Boolean = isKeyboardEnabled && !hasCompletedInitialModelSetup && isModelInstalled
}
