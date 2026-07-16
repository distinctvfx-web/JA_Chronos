package com.routineplanner.app.data

/** Lead-time unit for notifications. */
enum class OffsetUnit(val label: String, val minutes: Int) {
    MINUTE("minutes", 1),
    HOUR("hours", 60),
    DAY("days", 1440),
    WEEK("weeks", 10080);
    companion object { fun fromName(n: String?) = entries.firstOrNull { it.name == n } ?: DAY }
}

data class ReminderOffset(val value: Int, val unit: OffsetUnit) {
    fun totalMinutes(): Int = value * unit.minutes
    fun encode(): String = "$value:${unit.name}"
    fun describe(): String = "$value ${unit.label} before"

    companion object {
        fun parseList(csv: String): List<ReminderOffset> =
            csv.split(",").mapNotNull { token ->
                val parts = token.trim().split(":")
                if (parts.size != 2) return@mapNotNull null
                val v = parts[0].toIntOrNull() ?: return@mapNotNull null
                ReminderOffset(v, OffsetUnit.fromName(parts[1]))
            }
        fun encodeList(list: List<ReminderOffset>): String =
            list.take(3).joinToString(",") { it.encode() }
    }
}
