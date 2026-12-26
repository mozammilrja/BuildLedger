package com.buildledger.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.view.WindowManager
import androidx.test.runner.AndroidJUnitRunner
import com.buildledger.core.data.reminders.BootReceiver
import dagger.hilt.android.testing.HiltTestApplication

/** Instrumentation runner that swaps in Hilt's test application. */
class HiltTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, HiltTestApplication::class.java.name, context)

    /** Presses made by a test aren't touches to Android, which would switch the screen off in the middle of a long one. Kept on only while this test app is in front; nothing is woken. */
    override fun callActivityOnResume(activity: Activity) { super.callActivityOnResume(activity); activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    /** Android tells an app that was stopped that the phone has started. That can reach this process between two tests, when nothing can be injected; it has nothing to do with a test. */
    override fun onException(obj: Any?, e: Throwable): Boolean {
        if (obj !is BootReceiver || "HiltAndroidRule" !in e.message.orEmpty()) return super.onException(obj, e)
        // Android has answered the broadcast already and would do it a second time, which ends the process; taking the answer away prevents that.
        obj.goAsync(); return true
    }
}
