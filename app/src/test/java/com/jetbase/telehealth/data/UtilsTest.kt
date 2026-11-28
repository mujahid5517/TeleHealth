package com.jetbase.telehealth.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests for the pure helpers in [Utils.kt]. No Android classes are used. */
class UtilsTest {

    @Test
    fun isValidEmail_acceptsCommonValidAddresses() {
        assertTrue(isValidEmail("user@example.com"))
        assertTrue(isValidEmail("first.last+tag@sub.example.co.uk"))
        assertTrue(isValidEmail("USER123@EXAMPLE.ORG"))
    }

    @Test
    fun isValidEmail_trimsSurroundingWhitespace() {
        assertTrue(isValidEmail("  user@example.com  "))
        assertTrue(isValidEmail("\tuser@example.com\n"))
    }

    @Test
    fun isValidEmail_rejectsMalformedAddresses() {
        val invalid = listOf(
            "plainaddress",
            "user@",
            "@example.com",
            "user@example",
            "user@example.c",
            "user@@example.com",
            "user name@example.com"
        )
        invalid.forEach { assertFalse("Expected invalid email: $it", isValidEmail(it)) }
    }

    @Test
    fun isValidEmail_rejectsBlankAndWhitespaceOnlyInput() {
        assertFalse(isValidEmail(""))
        assertFalse(isValidEmail("   "))
    }

    @Test
    fun isValidPhone_acceptsDigitCountsWithinRange() {
        assertTrue(isValidPhone("1234567"))           // 7 digits, lower boundary
        assertTrue(isValidPhone("0712345678"))        // 10 digits
        assertTrue(isValidPhone("123456789012345"))   // 15 digits, upper boundary
        assertTrue(isValidPhone("+254 712 345 678")) // formatted international number
    }

    @Test
    fun isValidPhone_rejectsOutOfRangeDigitCounts() {
        assertFalse(isValidPhone("123456"))             // 6 digits
        assertFalse(isValidPhone("1234567890123456"))   // 16 digits
        assertFalse(isValidPhone(""))
        assertFalse(isValidPhone("12-34"))              // 4 digits
    }

    @Test
    fun isValidPhone_countsOnlyDigitsAndIgnoresFormattingAndLetters() {
        assertTrue(isValidPhone("Tel: +254 (712) 345-678 ext. 9"))
        assertFalse(isValidPhone("call me: abc-def"))
    }

    @Test
    fun parseTimeOfDay_parsesMidnightAndLastMinuteOfDay() {
        assertEquals(0, parseTimeOfDay("00:00"))
        assertEquals(23 * 60 + 59, parseTimeOfDay("23:59"))
    }

    @Test
    fun parseTimeOfDay_parsesTypicalAndWhitespacePaddedValues() {
        assertEquals(9 * 60 + 30, parseTimeOfDay("09:30"))
        assertEquals(12 * 60, parseTimeOfDay("12:00"))
        assertEquals(7 * 60 + 5, parseTimeOfDay(" 7:05 "))
    }

    @Test
    fun parseTimeOfDay_rejectsOutOfRangeAndMalformedValues() {
        val invalid = listOf("24:00", "23:60", "-1:00", "9", "09:30:00", "aa:bb", "", "09:aa")
        invalid.forEach { assertNull("Expected invalid time: $it", parseTimeOfDay(it)) }
    }

    @Test
    fun parseDateInput_parsesValidIsoDates() {
        assertNotNull(parseDateInput("2026-01-01"))
        assertNotNull(parseDateInput(" 2026-12-31 "))
        assertNotNull(parseDateInput("2000-02-29"))
    }

    @Test
    fun parseDateInput_returnsNullForInvalidDates() {
        val invalid = listOf("not-a-date", "", "   ", "01/01/2026", "2026/01/01", "January 1, 2026")
        invalid.forEach { assertNull("Expected invalid date: $it", parseDateInput(it)) }
    }

    @Test
    fun parseDateTimeInput_parsesValidValues() {
        assertNotNull(parseDateTimeInput("2026-01-01 09:30"))
        assertNotNull(parseDateTimeInput(" 2026-12-31 23:59 "))
        assertNotNull(parseDateTimeInput("2000-02-29 12:00"))
    }

    @Test
    fun parseDateTimeInput_returnsNullForInvalidValues() {
        val invalid = listOf("2026-01-01", "09:30", "not-a-date", "", "2026/01/01 09:30")
        invalid.forEach { assertNull("Expected invalid date-time: $it", parseDateTimeInput(it)) }
    }

    @Test
    fun distanceKm_returnsZeroForSamePoint() {
        assertEquals(0.0, distanceKm(-1.2868, 36.8172, -1.2868, 36.8172), 1e-9)
    }

    @Test
    fun distanceKm_nairobiToMombasaIsWithinExpectedRange() {
        val distance = distanceKm(-1.2868, 36.8172, -4.0435, 39.6682)
        assertTrue("Unexpected distance: $distance", distance in 350.0..550.0)
    }

    @Test
    fun distanceKm_isSymmetric() {
        val forward = distanceKm(-1.2868, 36.8172, -4.0435, 39.6682)
        val reverse = distanceKm(-4.0435, 39.6682, -1.2868, 36.8172)
        assertEquals(forward, reverse, 1e-9)
    }

    @Test
    fun formatDateTime_returnsPlaceholderForNonPositiveMillis() {
        assertEquals("Not set", formatDateTime(0L))
        assertEquals("Not set", formatDateTime(-1L))
        assertEquals("Not set", formatDateTime(0L, withTime = false))
        assertEquals("Not set", formatDateTime(-100L, withTime = false))
    }

    @Test
    fun formatTimeAndDate_returnPlaceholdersForNonPositiveMillis() {
        assertEquals("—", formatTime(0L))
        assertEquals("—", formatTime(-100L))
        assertEquals("—", formatDate(0L))
        assertEquals("—", formatDate(-100L))
    }

    @Test
    fun formatters_returnValuesForPositiveMillis() {
        val millis = 1_800_000_000_000L
        val dateTime = formatDateTime(millis)
        val dateOnly = formatDateTime(millis, withTime = false)
        val time = formatTime(millis)
        val date = formatDate(millis)

        assertTrue(dateTime.isNotBlank())
        assertFalse(dateTime == "Not set")
        assertTrue(dateOnly.isNotBlank())
        assertFalse(dateOnly == "Not set")
        assertTrue(time.isNotBlank())
        assertFalse(time == "—")
        assertTrue(date.isNotBlank())
        assertFalse(date == "—")
    }
}
