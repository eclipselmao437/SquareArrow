package com.squarearrow.model

import kotlin.math.abs

/**
 * Chess square using 0-based file (0=a..7=h) and rank (0=1..7=8).
 */
data class Square(
    val file: Int,
    val rank: Int,
) {
    init {
        require(file in 0..7) { "file must be in 0..7, was $file" }
        require(rank in 0..7) { "rank must be in 0..7, was $rank" }
    }

    fun toAlgebraic(): String = "${('a' + file)}${rank + 1}"

    companion object {
        fun fromOrNull(file: Int, rank: Int): Square? =
            if (file in 0..7 && rank in 0..7) Square(file = file, rank = rank) else null

        fun allSquares(): List<Square> = buildList(64) {
            for (rank in 0..7) {
                for (file in 0..7) {
                    add(Square(file = file, rank = rank))
                }
            }
        }
    }
}

/**
 * Directed arrow from one square to another, including L-shaped knight arrows.
 */
data class Arrow(
    val from: Square,
    val to: Square,
) {
    init {
        require(from != to) { "Arrow must connect two distinct squares" }
    }

    val isKnightMove: Boolean
        get() {
            val df = abs(to.file - from.file)
            val dr = abs(to.rank - from.rank)
            return (df == 1 && dr == 2) || (df == 2 && dr == 1)
        }

    /**
     * For L-shaped knight arrows, returns the corner square (long leg first, matching PC chess apps).
     * Returns null for non-knight arrows.
     */
    fun knightElbowSquare(): Square? {
        if (!isKnightMove) return null
        val df = abs(to.file - from.file)
        val dr = abs(to.rank - from.rank)
        return if (df > dr) {
            Square(file = to.file, rank = from.rank)
        } else {
            Square(file = from.file, rank = to.rank)
        }
    }
}

/**
 * Immutable set of drawn arrows with toggle/delete-on-redraw semantics.
 */
data class ArrowSet(
    val arrows: List<Arrow> = emptyList(),
) {
    fun toggle(from: Square, to: Square): ArrowSet {
        if (from == to) return this
        val candidate = Arrow(from, to)
        val updated = if (candidate in arrows) {
            arrows.filterNot { it == candidate }
        } else {
            arrows + candidate
        }
        return copy(arrows = updated)
    }

    fun clear(): ArrowSet = if (arrows.isEmpty()) this else ArrowSet()

    val isEmpty: Boolean get() = arrows.isEmpty()
}

/**
 * Maps local canvas coordinates (0..size) to and from 8x8 squares.
 */
data class BoardGeometry(
    val left: Float,
    val top: Float,
    val size: Float,
) {
    init {
        require(size > 0f) { "Board size must be positive" }
    }

    val cellSize: Float get() = size / 8f

    fun localPointToSquare(localX: Float, localY: Float): Square? {
        val insideX = localX >= 0f && localX < size
        val insideY = localY >= 0f && localY < size
        if (!insideX || !insideY) {
            return null
        }
        val file = (localX / cellSize).toInt().coerceIn(0, 7)
        val rowFromTop = (localY / cellSize).toInt().coerceIn(0, 7)
        val rank = (7 - rowFromTop).coerceIn(0, 7)
        return Square(file = file, rank = rank)
    }

    fun squareCenterLocal(square: Square): Pair<Float, Float> {
        val cx = (square.file + 0.5f) * cellSize
        val rowFromTop = 7 - square.rank
        val cy = (rowFromTop + 0.5f) * cellSize
        return cx to cy
    }
}
