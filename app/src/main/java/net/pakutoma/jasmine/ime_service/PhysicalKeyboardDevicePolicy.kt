package net.pakutoma.jasmine.ime_service

object PhysicalKeyboardDevicePolicy {
    private const val GOOGLE_AVD_FINGERPRINT_PREFIX = "google/sdk_gphone"
    private const val EMULATOR_AT_KEYBOARD_NAME = "AT Translated Set 2 keyboard"

    /** API 35 Google AVDs expose this phantom device even when hw.keyboard=no. */
    fun isKnownAvdHostKeyboard(
        isDebugBuild: Boolean,
        buildFingerprint: String,
        deviceName: String,
    ): Boolean = isDebugBuild &&
        buildFingerprint.startsWith(GOOGLE_AVD_FINGERPRINT_PREFIX) &&
        deviceName == EMULATOR_AT_KEYBOARD_NAME
}
