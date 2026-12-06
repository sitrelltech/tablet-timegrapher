// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Whose clock correction a take is read with (DECISIONS 68). */
class ClockKeyTest {
    private val usb = "11:USB Audio Device"
    private val builtIn = "15:Tablet:bottom"

    /**
     * With Whichever Android Picks, the correction is the microphone's Android routed the take to,
     * not one figure for any it picks. One typed before any was known is the first one heard's.
     */
    @Test
    fun withWhicheverAndroidPicksTheCorrectionIsTheMicrophoneHeard() {
        val before = AppSettings(clockPpm = mapOf("" to 12.0))
        assertEquals("", before.clockKey())
        val heard = before.heardFrom(usb, "USB Audio Device (USB)")
        assertEquals(usb, heard.clockKey())
        assertEquals("USB Audio Device (USB)", heard.heardName)
        assertEquals(mapOf(usb to 12.0), heard.clockPpm)
        // Android picks the tablet's own next time: it has no correction of its own, and the USB
        // microphone keeps its.
        val then = heard.heardFrom(builtIn, "Built-In Microphone (bottom)")
        assertEquals(builtIn, then.clockKey())
        assertEquals(null, then.clockPpm[builtIn])
        assertEquals(12.0, then.clockPpm[usb])
    }

    /** A microphone picked keeps its own correction; one under "" is not moved onto another. */
    @Test
    fun aMicrophonePickedKeepsItsOwn() {
        val picked = AppSettings(deviceKey = usb, clockPpm = mapOf(usb to 4.0, "" to 12.0))
        assertEquals(usb, picked.clockKey())
        val heard = picked.heardFrom(builtIn, "Built-In Microphone (bottom)")
        assertEquals(usb, heard.clockKey())
        assertEquals(mapOf(usb to 4.0, "" to 12.0), heard.clockPpm)
        // One that has its own keeps it.
        val own = AppSettings(clockPpm = mapOf("" to 12.0, usb to 4.0)).heardFrom(usb, "USB")
        assertEquals(4.0, own.clockPpm[usb])
        // A file and the demo watch keep theirs apart.
        assertEquals("file", AppSettings(input = InputKind.File).clockKey())
        assertEquals("demo", AppSettings(input = InputKind.Demo).clockKey())
    }
}
