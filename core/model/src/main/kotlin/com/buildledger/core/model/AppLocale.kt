package com.buildledger.core.model

import java.util.Locale

/**
 * The app is in English on every phone (owner, 25/12/2026). Without a language of its own it would take over the phone's: months and days in Hindi, digits in Marathi,
 * lines from right to left in Urdu. [NAMES] goes with every pattern that writes a word, [SCREEN] is the language of the app's window. `EnglishOnlyTest` watches over it.
 */
object AppLocale {
    /** Dec, Saturday, 09:30 AM. */
    val NAMES: Locale = Locale.ENGLISH
    /** Indian English: also for Android's own date picker. */
    val SCREEN: Locale = Locale.forLanguageTag("en-IN")
}
