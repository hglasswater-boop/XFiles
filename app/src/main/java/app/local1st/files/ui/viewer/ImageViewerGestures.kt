package app.local1st.files.ui.viewer

internal enum class ImageTapAction { Previous, ToggleBars, Next }

internal fun imageTapAction(x: Float, width: Int, zoomed: Boolean): ImageTapAction = when {
    zoomed || width <= 0 -> ImageTapAction.ToggleBars
    x < width / 3f -> ImageTapAction.Previous
    x >= width * 2f / 3f -> ImageTapAction.Next
    else -> ImageTapAction.ToggleBars
}

internal fun imageTapDestination(
    action: ImageTapAction,
    current: Int,
    count: Int,
    enabled: Boolean,
): Int? {
    if (!enabled || current !in 0 until count) return null
    val destination = when (action) {
        ImageTapAction.Previous -> current - 1
        ImageTapAction.Next -> current + 1
        ImageTapAction.ToggleBars -> return null
    }
    return destination.takeIf { it in 0 until count }
}
