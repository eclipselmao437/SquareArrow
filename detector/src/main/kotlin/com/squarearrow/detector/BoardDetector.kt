package com.squarearrow.detector

/**
 * Pure-Kotlin board rectangle in image/screen pixel coordinates.
 */
data class BoardRect(
    val left: Float,
    val top: Float,
    val size: Float,
) {
    init {
        require(size > 0f) { "Board size must be positive" }
    }

    val right: Float get() = left + size
    val bottom: Float get() = top + size
    val squareSize: Float get() = size / BOARD_CELLS
}

data class DetectionResult(
    val rect: BoardRect,
    val confidence: Float,
    val matchedSquares: Int,
)

enum class DetectionProfile {
    CHESS_APP_PORTRAIT,
    GENERAL_OR_VIDEO,
}

/**
 * Pure Kotlin/JVM board detector contract.
 * Full pixel-gradient & checkerboard implementation lands in M1.
 */
interface BoardDetector {
    fun detect(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        profile: DetectionProfile,
    ): DetectionResult?
}

class StubBoardDetector : BoardDetector {
    override fun detect(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        profile: DetectionProfile,
    ): DetectionResult? {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) {
            return null
        }
        return null
    }
}

const val BOARD_CELLS = 8
