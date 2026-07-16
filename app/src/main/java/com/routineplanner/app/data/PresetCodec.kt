package com.routineplanner.app.data

import com.routineplanner.app.data.entity.CardioPlan
import com.routineplanner.app.data.entity.MealPlan
import com.routineplanner.app.data.entity.StrengthPlan

data class PlannerSnapshot(
    val cardio: List<CardioPlan>,
    val strength: List<StrengthPlan>,
    val meals: List<MealPlan>
)

/**
 * Robust planner serializer. EVERY field (including numbers/booleans) is encoded
 * length-prefixed as "<len>:<text>" and concatenated; records are newline-
 * separated and begin with a one-char type tag also length-prefixed. This makes
 * parsing a simple sequential read with no delimiter ambiguity.
 */
object PresetCodec {
    private fun enc(s: String) = "${s.length}:$s"

    private class Reader(val s: String) {
        var i = 0
        fun next(): String {
            val colon = s.indexOf(':', i)
            val len = s.substring(i, colon).toInt()
            val from = colon + 1
            val to = from + len
            i = to
            return s.substring(from, to)
        }
        fun hasMore() = i < s.length
    }

    fun encode(snap: PlannerSnapshot): String {
        val sb = StringBuilder()
        snap.cardio.forEach { c ->
            sb.append(enc("C")).append(enc(c.dayIndex.toString())).append(enc(c.machine))
              .append(enc(c.measureByDistance.toString()))
              .append(enc(c.distanceKm.toString())).append(enc(c.durationMinutes.toString()))
              .append(enc(c.intensity)).append(enc(c.section))
              .append(enc(c.enabled.toString())).append('\n')
        }
        snap.strength.forEach { s ->
            sb.append(enc("S")).append(enc(s.dayIndex.toString())).append(enc(s.workout))
              .append(enc(s.section)).append(enc(s.enabled.toString())).append('\n')
        }
        snap.meals.forEach { m ->
            sb.append(enc("M")).append(enc(m.kind)).append(enc(m.dayNames))
              .append(enc(m.section)).append(enc(m.enabled.toString())).append('\n')
        }
        return sb.toString()
    }

    fun decode(payload: String): PlannerSnapshot {
        val cardio = mutableListOf<CardioPlan>()
        val strength = mutableListOf<StrengthPlan>()
        val meals = mutableListOf<MealPlan>()
        payload.split("\n").filter { it.isNotBlank() }.forEach { line ->
            runCatching {
                val r = Reader(line)
                when (r.next()) {
                    "C" -> cardio.add(CardioPlan(
                        dayIndex = r.next().toInt(),
                        machine = r.next(),
                        measureByDistance = r.next().toBoolean(),
                        distanceKm = r.next().toFloat(),
                        durationMinutes = r.next().toInt(),
                        intensity = r.next(),
                        section = r.next(),
                        enabled = r.next().toBoolean()
                    ))
                    "S" -> strength.add(StrengthPlan(
                        dayIndex = r.next().toInt(),
                        workout = r.next(),
                        section = r.next(),
                        enabled = r.next().toBoolean()
                    ))
                    "M" -> meals.add(MealPlan(
                        kind = r.next(),
                        dayNames = r.next(),
                        section = r.next(),
                        enabled = r.next().toBoolean()
                    ))
                }
            }
        }
        return PlannerSnapshot(cardio, strength, meals)
    }
}
