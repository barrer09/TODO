package com.drift.todo.ui.app

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeOrbitTest {
    @Test
    fun parseOrbitTime_acceptsSingleOrTwoDigitHoursAndFullWidthColon() {
        assertEquals(LocalTime.of(9, 30), parseOrbitTime("9:30"))
        assertEquals(LocalTime.of(9, 45), parseOrbitTime("09:45"))
        assertEquals(LocalTime.of(18, 5), parseOrbitTime(" 18：05 "))
        assertEquals(LocalTime.of(0, 0), parseOrbitTime("0:00"))
    }

    @Test
    fun parseOrbitTime_rejectsInvalidTimesAndFormats() {
        assertNull(parseOrbitTime(""))
        assertNull(parseOrbitTime("24:00"))
        assertNull(parseOrbitTime("12:60"))
        assertNull(parseOrbitTime("12:5"))
        assertNull(parseOrbitTime("noon"))
    }
}
