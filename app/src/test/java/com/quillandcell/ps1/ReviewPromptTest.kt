package com.quillandcell.ps1

import com.quillandcell.ps1.data.ReviewPrompt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptTest {
    @Test fun notBeforeThreeLongSessions() {
        assertFalse(ReviewPrompt.isDue(false, 0))
        assertFalse(ReviewPrompt.isDue(false, 2))
        assertTrue(ReviewPrompt.isDue(false, 3))
    }
    @Test fun neverAgainOnceAsked() {
        assertFalse(ReviewPrompt.isDue(true, 3))
        assertFalse(ReviewPrompt.isDue(true, 50))
    }
}
