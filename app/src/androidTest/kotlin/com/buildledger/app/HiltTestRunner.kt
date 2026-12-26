package com.buildledger.app

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import com.buildledger.core.data.reminders.BootReceiver
import dagger.hilt.android.testing.HiltTestApplication

/** Instrumentation runner that swaps in Hilt's test application. */
class HiltTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, HiltTestApplication::class.java.name, context)

    /** Android tells an app that was stopped that the phone has started. That can reach this process between two tests, when nothing can be injected; it has nothing to do with a test. */
    override fun onException(obj: Any?, e: Throwable): Boolean {
        if (obj !is BootReceiver || "HiltAndroidRule" !in e.message.orEmpty()) return super.onException(obj, e)
        // Android has answered the broadcast already and would do it a second time, which ends the process; taking the answer away prevents that.
        obj.goAsync(); return true
    }
}
