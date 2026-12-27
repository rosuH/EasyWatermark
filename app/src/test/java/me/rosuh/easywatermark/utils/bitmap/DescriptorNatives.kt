package me.rosuh.easywatermark.utils.bitmap

import android.graphics.BitmapFactory
import java.io.File
import java.io.FileInputStream

/**
 * Robolectric's native runtime can abort the JVM when the first `decodeFileDescriptor` of a sandbox
 * comes from several threads at once (macOS arm64). Tests that decode in parallel make that call here
 * first, from the test thread. Devices load these classes at boot.
 */
internal fun loadDescriptorNatives(dir: File) {
    val empty = File(dir, "descriptor-natives").apply { writeBytes(ByteArray(1)) }
    FileInputStream(empty).use { BitmapFactory.decodeFileDescriptor(it.fd) }
}
