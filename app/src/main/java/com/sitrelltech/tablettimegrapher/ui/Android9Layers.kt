// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher.ui

import android.os.Build
import java.lang.reflect.Method

/**
 * Lets Compose keep its layers in the platform's display lists on Android
 * 9, as it does on every other Android this app runs on.
 *
 * Compose keeps each layer of a screen in an `android.view.RenderNode`.
 * That class became public in Android 10, and on Android 6 to 8 an app may
 * use it though it is hidden. Android 9 alone refuses it to an app built
 * for 9 or later, and Compose then falls back to keeping each layer in a
 * view of its own. That way works, and costs: whenever a layer is drawn
 * again its view is hidden and shown to make the platform take the new
 * drawing, which marks the window as changed a second time, so the whole
 * window is drawn twice for every change, the second time for nothing.
 * Measured on a Fire tablet running Android 9 (2026-12-04): each move of
 * the Paper Strip's pen made two frames, 28 frames a second where 14 were
 * asked for.
 *
 * This asks the platform's runtime to let this app's own process use those
 * two classes, and nothing else that is hidden. It changes no setting of
 * the tablet and reaches nothing outside this app. Where the runtime says
 * no, Compose falls back as before and the app is only slower.
 */
internal object Android9Layers {
    /** The two classes Compose's display-list layers are made of on Android 9. */
    private val needed = arrayOf("Landroid/view/RenderNode;", "Landroid/view/DisplayListCanvas;")

    /**
     * Ask for them, before the first screen is composed. True where the
     * runtime agreed; false on any other Android, where there is nothing to
     * ask, and where it would not.
     */
    fun allow(): Boolean {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.P) return false
        return try {
            // The runtime's own class is hidden too: it is looked up by the platform's
            // reflection, which may see it, not by this app's.
            val forName = Class::class.java.getDeclaredMethod("forName", String::class.java)
            val methodOf = Class::class.java.getDeclaredMethod(
                "getDeclaredMethod", String::class.java, arrayOf<Class<*>>().javaClass,
            )
            val runtime = forName.invoke(null, "dalvik.system.VMRuntime") as Class<*>
            val current = methodOf.invoke(runtime, "getRuntime", null) as Method
            val exempt = methodOf.invoke(
                runtime, "setHiddenApiExemptions", arrayOf<Class<*>>(needed.javaClass),
            ) as Method
            exempt.invoke(current.invoke(null), needed)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
