// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.audio

import com.sitrelltech.tablettimegrapher.audio.MicCapture.Route
import org.junit.Assert.assertEquals
import org.junit.Test

/** What each of Android's reports of a recording's route is to the take (DECISIONS 69). */
class RouteTest {
    private val usb = "11:USB Audio Device"
    private val builtIn = "15:Tablet:bottom"

    /** Routed at the start: the same microphone again is nothing; another is a move. */
    @Test
    fun aMicrophoneNamedAtTheStartIsMovedFrom() {
        assertEquals(Route.Same, MicCapture.routeOf(usb, usb, usb))
        assertEquals(Route.Moved, MicCapture.routeOf(usb, usb, builtIn))
    }

    /**
     * Not named by Android in the first moments, the take starts as the microphone picked, or as
     * none: Android's first report names it, and is not a move, which would have broken the take
     * at its start.
     */
    @Test
    fun aMicrophoneNamedLateIsNamedNotMoved() {
        assertEquals(Route.Named, MicCapture.routeOf(null, Inputs.UNNAMED_KEY, usb))
        assertEquals(Route.Same, MicCapture.routeOf(null, usb, usb))
        assertEquals(Route.Named, MicCapture.routeOf(null, usb, builtIn))
    }
}
