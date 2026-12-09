package com.akshat.staffregister.domain

import kotlin.random.Random

// The entrance plays in full on every open, with a tap to skip (owner's choice after U1), so there
// is no longer a rule choosing between a full and a short one.

object Greetings {
    fun salutation(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..23 -> "Good evening"
        else -> "Hello"
    }

    /**
     * e.g. "Good morning, Amit", "Welcome back, Amit", or without the name when none is set. The very
     * first time the app is opened it is a plain "Welcome": there is nothing to come back to yet.
     */
    fun title(hour: Int, name: String, random: Random, firstOpen: Boolean = false): String {
        val n = name.trim()
        if (firstOpen) return if (n.isEmpty()) "Welcome" else "Welcome, $n"
        val options = if (n.isEmpty()) {
            listOf(salutation(hour), "Welcome back", "Hello")
        } else {
            listOf("${salutation(hour)}, $n", "Welcome back, $n", "Hello, $n")
        }
        return options[random.nextInt(options.size)]
    }

    val subtitles = listOf(
        "Let's get today's register done",
        "Ready when you are",
        "Everything in one place",
        "Keep it simple today",
        "Have a great day"
    )

    /** The line under the greeting on the very first open. */
    const val FIRST_SUBTITLE = "Your shop's books, in one place"

    fun subtitle(random: Random, firstOpen: Boolean = false): String =
        if (firstOpen) FIRST_SUBTITLE else subtitles[random.nextInt(subtitles.size)]
}
