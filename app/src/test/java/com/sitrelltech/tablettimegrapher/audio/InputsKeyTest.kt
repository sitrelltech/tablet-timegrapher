// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

import android.media.AudioDeviceInfo
import com.sitrelltech.tablettimegrapher.settings.AppSettings
import com.sitrelltech.tablettimegrapher.settings.withCurrentKeys
import org.junit.Assert.assertEquals
import org.junit.Test

/** The key a microphone is known by (DECISIONS 67). */
class InputsKeyTest {
    private val usb = AudioDeviceInfo.TYPE_USB_DEVICE

    /** A USB microphone's key leaves out the card number Android gave it this time; others keep their address. */
    @Test
    fun aUsbMicrophoneIsKnownByItsKindAndName() {
        assertEquals("$usb:USB Audio Device", Inputs.keyOf(usb, "USB Audio Device", "card=1;device=0"))
        assertEquals("$usb:USB Audio Device", Inputs.keyOf(usb, "USB Audio Device", "card=2;device=0"))
        val headset = AudioDeviceInfo.TYPE_USB_HEADSET
        assertEquals("$headset:Mic", Inputs.keyOf(headset, "Mic", "card=1;device=0"))
        val builtIn = AudioDeviceInfo.TYPE_BUILTIN_MIC
        assertEquals("$builtIn:Tablet:bottom", Inputs.keyOf(builtIn, "Tablet", "bottom"))
        val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        assertEquals("$bluetooth:Phones:AA:BB:CC:DD:EE:FF", Inputs.keyOf(bluetooth, "Phones", "AA:BB:CC:DD:EE:FF"))
        // A colon in a name would read as the end of it.
        assertEquals("$usb:Mic A B", Inputs.keyOf(usb, "Mic A:B", null))
    }

    /** A key an earlier version wrote reads as this one writes it, and a key it writes stays as it is. */
    @Test
    fun anEarlierKeyReadsAsTheKeyNow() {
        assertEquals("$usb:USB Audio Device", Inputs.current("$usb:USB Audio Device:card=1;device=0"))
        assertEquals("$usb:USB Audio Device", Inputs.current("$usb:USB Audio Device"))
        // A name with a colon in it was written as it was: all of it is the name.
        assertEquals("$usb:Mic A B", Inputs.current("$usb:Mic A:B:card=1;device=0"))
        assertEquals(Inputs.keyOf(usb, "Mic A:B", "card=1;device=0"), Inputs.current("$usb:Mic A:B:card=1;device=0"))
        val builtIn = AudioDeviceInfo.TYPE_BUILTIN_MIC
        assertEquals("$builtIn:Tablet:bottom", Inputs.current("$builtIn:Tablet:bottom"))
        assertEquals("", Inputs.current(""))
        assertEquals("file", Inputs.current("file"))
        // The settings' choice of input and its clock corrections.
        val was = AppSettings(
            deviceKey = "$usb:USB Audio Device:card=1;device=0",
            clockPpm = mapOf("$usb:USB Audio Device:card=1;device=0" to 12.0, "" to 3.0),
        )
        val now = was.withCurrentKeys()
        assertEquals("$usb:USB Audio Device", now.deviceKey)
        assertEquals(mapOf("$usb:USB Audio Device" to 12.0, "" to 3.0), now.clockPpm)
    }
}
