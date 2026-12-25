package com.buildledger.app.lock

import android.app.Activity
import android.view.View
import android.view.inspector.WindowInspector

/**
 * Hides everything the app shows, in every window of the process (screens, dialogs, sheets, menus, text toolbars), without
 * waiting for Compose to draw another frame. Used while the app is off screen and while it is locked, so returning to it can't
 * flash its content. Composition and typed input are kept. The lock's own window is left alone.
 */
class AppLockShield(private val activity: Activity) {
    private var lockWindow: View? = null
    private val hidden = mutableSetOf<View>()

    fun hide() {
        val decor = activity.window.decorView
        val content = activity.findViewById<View>(android.R.id.content)
        (WindowInspector.getGlobalWindowViews().filter { it !== decor && it !== lockWindow } + listOfNotNull(content)).forEach {
            if (it.visibility == View.VISIBLE) { it.visibility = View.INVISIBLE; hidden += it }
        }
    }

    /** The window that shows the lock screen; it may open just before or after [hide]. */
    fun setLockWindow(view: View) {
        lockWindow = view
        hidden -= view
        view.visibility = View.VISIBLE
    }

    fun show() {
        lockWindow = null
        hidden.forEach { it.visibility = View.VISIBLE }
        hidden.clear()
    }
}
