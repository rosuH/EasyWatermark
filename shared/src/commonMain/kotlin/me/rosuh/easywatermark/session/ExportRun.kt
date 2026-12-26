package me.rosuh.easywatermark.session

import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark

/**
 * What an export job drew its photos with: the watermark it read from the store and where each photo
 * had it. A copy, because the job itself writes size, state and result into its [ImageInfo]s. The
 * job's results are out of date once the batch no longer [matches].
 */
data class ExportRun(val waterMark: WaterMark, val placements: Map<MediaRef, ExportPlacement>) {
    /** Whether an export of [images] with [waterMark] now would write what this job wrote. */
    fun matches(waterMark: WaterMark, images: List<ImageInfo>): Boolean =
        this.waterMark == waterMark && placements == exportPlacements(images)
}

/** One photo's own watermark position ([ImageInfo.offsetX], [ImageInfo.offsetY]). */
data class ExportPlacement(val offsetX: Float, val offsetY: Float)

internal fun exportPlacements(images: List<ImageInfo>): Map<MediaRef, ExportPlacement> =
    images.associate { it.uri to ExportPlacement(it.offsetX, it.offsetY) }
