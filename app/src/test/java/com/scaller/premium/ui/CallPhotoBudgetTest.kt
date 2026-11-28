package com.scaller.premium.ui

import org.junit.Assert.*
import org.junit.Test

class CallPhotoBudgetTest {
    @Test fun smallImagesRetainTheirOriginalSize() {
        assertEquals(1, callPhotoSampleSize(600, 900))
    }

    @Test fun largePortraitLandscapeAndExtremeHeadersRemainBounded() {
        for ((width, height) in listOf(2400 to 1800, 4000 to 6000, 8192 to 8192,
            Int.MAX_VALUE to Int.MAX_VALUE, Int.MAX_VALUE to 1, 1 to Int.MAX_VALUE)) {
            val sample = requireNotNull(callPhotoSampleSize(width, height))
            assertTrue(sample > 0 && (sample and (sample - 1)) == 0)
            val sampledWidth = (width.toLong() + sample - 1) / sample
            val sampledHeight = (height.toLong() + sample - 1) / sample
            assertTrue(sampledWidth <= CALL_PHOTO_MAX_SIDE && sampledHeight <= CALL_PHOTO_MAX_SIDE)
            assertTrue(sampledWidth * sampledHeight <= CALL_PHOTO_MAX_PIXELS)
        }
    }

    @Test fun malformedDimensionsAreRejectedBeforeDecoding() {
        for ((width, height) in listOf(0 to 100, 100 to 0, -1 to 100, 100 to -1)) {
            assertNull(callPhotoSampleSize(width, height))
        }
    }
}
