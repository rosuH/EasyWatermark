package me.rosuh.easywatermark.session

import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark

/**
 * What an export job drew its photos with: the live watermark when it started and where each photo
 * had it. A copy, because the job itself writes size, state and result into its [ImageInfo]s. The
 * job's results are out of date once the batch no longer [matches].
 */
data class ExportRun(val waterMark: WaterMark, val placements: Map<MediaRef, ExportPlacement>) {
    /** Whether an export of [images] with [waterMark] now would write what this job wrote. */
    fun matches(waterMark: WaterMark, images: List<ImageInfo>): Boolean =
        this.waterMark == waterMark && placements == exportPlacements(images)
}

/** How a job wrote its files, and the [resets] of the photos' job states before it. */
internal data class ExportOutput(val format: ImageFormat, val quality: Int, val resets: Int)

/** One photo's own watermark position ([ImageInfo.offsetX], [ImageInfo.offsetY]). */
data class ExportPlacement(val offsetX: Float, val offsetY: Float)

internal fun exportPlacements(images: List<ImageInfo>): Map<MediaRef, ExportPlacement> =
    images.associate { it.uri to ExportPlacement(it.offsetX, it.offsetY) }
