package com.squarearrow.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardDetectorContractTest {

    @Test
    fun boardRectComputesBoundsAndSquareSize() {
        val rect = BoardRect(left = 40f, top = 200f, size = 800f)
        assertEquals(840f, rect.right, 0.001f)
        assertEquals(1000f, rect.bottom, 0.001f)
        assertEquals(100f, rect.squareSize, 0.001f)
    }

    @Test
    fun stubDetectorReturnsNullWithoutGuessing() {
        val detector = StubBoardDetector()
        val result = detector.detect(
            argbPixels = IntArray(64),
            width = 8,
            height = 8,
            profile = DetectionProfile.CHESS_APP_PORTRAIT,
        )
        assertNull(result)
    }
}
