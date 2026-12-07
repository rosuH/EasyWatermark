package me.rosuh.easywatermark.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.crash_mail
import me.rosuh.easywatermark.shared.generated.resources.email_subject
import me.rosuh.easywatermark.shared.generated.resources.tip_not_mail_found
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.utils.ktx.formatDate

/**
 * Recovery mode's report (ADR-0016, design system v21 Recovery). Needs only the Activity and the
 * stored stack trace: recovery runs because the app keeps crashing, so it must not start the
 * product ViewModel, repositories or the Koin graph, which may be what fails.
 */
internal object RecoveryReport {

    /**
     * The device and crash details exactly as the page shows them and as they are sent (no hidden
     * fields): app version, system and device, the time the page opened, a blank line, the stack.
     */
    fun build(stackTrace: String): String = buildString {
        appendLine("EasyWatermark ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}")
        appendLine(
            "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT} · " +
                "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}, ${Build.PRODUCT})",
        )
        appendLine(System.currentTimeMillis().formatDate("yyyy-MM-dd HH:mm"))
        appendLine()
        append(stackTrace)
    }

    /** Hands [report] to a mail app, addressed and filled in; a toast says so when there is none. */
    fun sendByEmail(activity: Activity, report: String) {
        val mainContent = "Dear developer, here are my crash info:\n```\n$report\n```"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "message/rfc822"
            putExtra(Intent.EXTRA_EMAIL, arrayOf("hi@rosuh.me"))
            putExtra(Intent.EXTRA_SUBJECT, sharedString(Res.string.email_subject))
            putExtra(Intent.EXTRA_TEXT, mainContent)
        }
        try {
            activity.startActivity(Intent.createChooser(intent, sharedString(Res.string.crash_mail)))
        } catch (e: ActivityNotFoundException) {
            e.printStackTrace()
            AndroidToasts.show(activity, sharedString(Res.string.tip_not_mail_found), EwmToastKind.Failure)
        }
    }
}
