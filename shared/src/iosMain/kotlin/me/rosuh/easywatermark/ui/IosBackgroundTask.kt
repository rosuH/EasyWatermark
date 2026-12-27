package me.rosuh.easywatermark.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid

/** Short work that has to finish although the app has just left the screen. */
internal object IosBackgroundTask {
    /** Runs [work] on [scope]; UIKit holds off the suspension of the process until it is done. */
    fun run(scope: CoroutineScope, name: String, work: suspend () -> Unit) {
        val app = UIApplication.sharedApplication
        var task = UIBackgroundTaskInvalid
        fun end() {
            if (task == UIBackgroundTaskInvalid) return
            app.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
        task = app.beginBackgroundTaskWithName(name, expirationHandler = ::end)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { work() }.invokeOnCompletion {
            // On the main thread, as beginBackgroundTask and the expiration handler are.
            CoroutineScope(Dispatchers.Main).launch { end() }
        }
    }
}
