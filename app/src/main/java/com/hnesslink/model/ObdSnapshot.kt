package com.hnesslink.model

/** One live OBD snapshot. Missing values are null. */
data class ObdSnapshot(
    val rpm: Float? = null,
    val speedKmh: Float? = null,
    val coolantC: Float? = null,
    val fuelPercent: Float? = null,
    val voltage: Float? = null,
    val updatedAtMs: Long = 0L,
)
