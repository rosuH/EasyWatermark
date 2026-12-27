package me.rosuh.easywatermark.render

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/**
 * Filmstrip neighbor indices around [focus] (exclusive), nearest first and forward first:
 * +1, −1, +2, −2, … Out-of-range indices are dropped.
 *
 * The order of [PreviewImageRepository.warmNeighbors] (focus±2 Sources): a warm that is cut short, or that the budget
 * stops, has then done the photos the user reaches first. Not PhotoKit.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun neighborIndices(focus: Int, size: Int, radius: Int = 2): List<Int> {
    if (focus !in 0 until size || radius < 1) return emptyList()
    return buildList {
        for (distance in 1..radius) {
            if (focus + distance < size) add(focus + distance)
            if (focus - distance >= 0) add(focus - distance)
        }
    }
}
