package com.hnesslink.model

/** One diagnostic trouble code read from the ECU. */
data class Dtc(
    val code: String,
    val description: String,
    val pending: Boolean = false,
)
