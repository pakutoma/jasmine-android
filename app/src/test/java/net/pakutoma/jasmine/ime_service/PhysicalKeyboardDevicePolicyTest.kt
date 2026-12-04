package net.pakutoma.jasmine.ime_service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicalKeyboardDevicePolicyTest {

    @Test
    fun debugGoogleAvdPhantomKeyboardIsIgnored() {
        assertTrue(
            PhysicalKeyboardDevicePolicy.isKnownAvdHostKeyboard(
                isDebugBuild = true,
                buildFingerprint =
                    "google/sdk_gphone64_x86_64/emu64xa:15/build:user/release-keys",
                deviceName = "AT Translated Set 2 keyboard",
            )
        )
    }

    @Test
    fun releaseBuildNeverIgnoresKeyboard() {
        assertFalse(
            PhysicalKeyboardDevicePolicy.isKnownAvdHostKeyboard(
                isDebugBuild = false,
                buildFingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/build:user/release-keys",
                deviceName = "AT Translated Set 2 keyboard",
            )
        )
    }

    @Test
    fun realDeviceOrDifferentKeyboardIsNotIgnored() {
        assertFalse(
            PhysicalKeyboardDevicePolicy.isKnownAvdHostKeyboard(
                isDebugBuild = true,
                buildFingerprint = "samsung/e3qxxx/e3q:15/build:user/release-keys",
                deviceName = "AT Translated Set 2 keyboard",
            )
        )
        assertFalse(
            PhysicalKeyboardDevicePolicy.isKnownAvdHostKeyboard(
                isDebugBuild = true,
                buildFingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/build:user/release-keys",
                deviceName = "Bluetooth Keyboard",
            )
        )
    }
}
