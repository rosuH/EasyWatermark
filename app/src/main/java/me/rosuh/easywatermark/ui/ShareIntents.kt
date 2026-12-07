package me.rosuh.easywatermark.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/**
 * The share-out intent of the export (Share after an export, and share without saving, ADR-0048).
 *
 * One photo goes as [Intent.ACTION_SEND], several as [Intent.ACTION_SEND_MULTIPLE] (whether the
 * receiving app takes several is up to it). Every URI is also in the intent's [ClipData], so the
 * read grant covers all of them: the receiver may read a FileProvider output of the share cache only
 * through that grant, and often reads it after the share sheet has closed.
 */
object ShareIntents {

    fun build(uris: List<Uri>, mimeType: String = "image/*"): Intent? {
        if (uris.isEmpty()) return null
        return Intent().apply {
            type = mimeType
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_STREAM, uris.single())
            } else {
                action = Intent.ACTION_SEND_MULTIPLE
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            clipData = ClipData.newRawUri(null, uris.first()).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
        }
    }

    /**
     * What the host starts: [build] wrapped in the system share sheet ([Intent.createChooser]), so the
     * user is not shown the "Just once / Always" resolver. The chooser carries the read grant and the
     * [ClipData] too, so the app picked in it can read every URI. No [Intent.FLAG_ACTIVITY_NEW_TASK]
     * on either intent: the host starts it from its Activity, and the flag made the receiving app
     * open in its own task.
     */
    fun chooser(uris: List<Uri>, mimeType: String = "image/*"): Intent? {
        val send = build(uris, mimeType) ?: return null
        return Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = send.clipData
        }
    }
}
