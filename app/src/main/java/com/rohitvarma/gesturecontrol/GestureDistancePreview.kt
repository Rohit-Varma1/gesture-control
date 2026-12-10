package com.rohitvarma.gesturecontrol

internal enum class GestureDistancePreviewType {
    SHORT_INWARD,
    SHORT_ALONG_EDGE,
    SHARED_LONG,
    RETURN_TO_EDGE,
}

internal data class GestureDistancePreviewAnchor(
    val side: HandleSide,
    val x: Float,
    val y: Float,
    val color: Int,
)

internal data class GestureDistancePreviewSegment(
    val start: ScreenPoint,
    val end: ScreenPoint,
)

internal fun gestureDistancePreviewSegments(
    type: GestureDistancePreviewType,
    anchor: GestureDistancePreviewAnchor,
    distancePixels: Float,
    boundsWidth: Float,
    boundsHeight: Float,
): List<GestureDistancePreviewSegment> {
    val start = ScreenPoint(
        x = anchor.x.coerceIn(0f, boundsWidth.coerceAtLeast(0f)),
        y = anchor.y.coerceIn(0f, boundsHeight.coerceAtLeast(0f)),
    )
    val distance = distancePixels.coerceAtLeast(0f)
    val inwardEnd = ScreenPoint(
        x = when (anchor.side) {
            HandleSide.LEFT -> start.x + distance
            HandleSide.RIGHT -> start.x - distance
        }.coerceIn(0f, boundsWidth.coerceAtLeast(0f)),
        y = start.y,
    )
    val edgeUpEnd = ScreenPoint(
        x = start.x,
        y = (start.y - distance).coerceAtLeast(0f),
    )
    val edgeDownEnd = ScreenPoint(
        x = start.x,
        y = (start.y + distance).coerceAtMost(boundsHeight.coerceAtLeast(0f)),
    )

    return when (type) {
        GestureDistancePreviewType.SHORT_INWARD,
        GestureDistancePreviewType.RETURN_TO_EDGE,
        -> listOf(GestureDistancePreviewSegment(start, inwardEnd))

        GestureDistancePreviewType.SHORT_ALONG_EDGE -> listOf(
            GestureDistancePreviewSegment(start, edgeUpEnd),
            GestureDistancePreviewSegment(start, edgeDownEnd),
        )

        GestureDistancePreviewType.SHARED_LONG -> listOf(
            GestureDistancePreviewSegment(start, inwardEnd),
            GestureDistancePreviewSegment(start, edgeUpEnd),
            GestureDistancePreviewSegment(start, edgeDownEnd),
        )
    }.filterNot { it.start == it.end }
}
