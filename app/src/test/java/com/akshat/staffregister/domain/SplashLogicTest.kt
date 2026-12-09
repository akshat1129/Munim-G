package com.akshat.staffregister.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SplashLogicTest {
    @Test fun salutationFollowsTheHour() {
        assertEquals("Hello", Greetings.salutation(2))
        assertEquals("Good morning", Greetings.salutation(5))
        assertEquals("Good morning", Greetings.salutation(11))
        assertEquals("Good afternoon", Greetings.salutation(12))
        assertEquals("Good afternoon", Greetings.salutation(16))
        assertEquals("Good evening", Greetings.salutation(17))
        assertEquals("Good evening", Greetings.salutation(23))
    }

    @Test fun titleUsesTheNameWhenSet() {
        repeat(30) { seed ->
            assertTrue(Greetings.title(9, "  Amit ", Random(seed)).endsWith(", Amit"))
        }
    }

    @Test fun titleWithoutANameHasNoDanglingComma() {
        repeat(30) { seed ->
            assertFalse(Greetings.title(9, "   ", Random(seed)).contains(","))
        }
    }

    @Test fun firstOpenNeverSaysWelcomeBack() {
        repeat(30) { seed ->
            assertEquals("Welcome", Greetings.title(9, "", Random(seed), firstOpen = true))
            assertEquals("Welcome, Amit", Greetings.title(20, " Amit ", Random(seed), firstOpen = true))
            assertEquals(Greetings.FIRST_SUBTITLE, Greetings.subtitle(Random(seed), firstOpen = true))
        }
    }

    @Test fun laterOpensMaySayWelcomeBack() {
        val titles = (0 until 60).map { Greetings.title(9, "", Random(it)) }.toSet()
        assertTrue("Welcome back" in titles)
        assertFalse("Welcome" in titles)
    }

    @Test fun subtitleIsOneOfTheKnownLines() {
        repeat(30) { seed -> assertTrue(Greetings.subtitle(Random(seed)) in Greetings.subtitles) }
    }
}
