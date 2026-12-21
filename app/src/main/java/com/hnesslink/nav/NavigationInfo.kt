package com.hnesslink.nav

/** One turn-by-turn instruction read from a map app notification. */
data class NavigationInfo(
    val instruction: String,
    val distance: String = "",
    val eta: String = "",
    val tripSummary: String = "",
    /** Name of the map app that posted the instruction. */
    val source: String = "Google Maps",
    /** True when the notification has no turn text, so HnessLink only reports voice guidance. */
    val voiceOnly: Boolean = false,
)
