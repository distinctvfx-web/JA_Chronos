package com.routineplanner.app.notification

import android.content.Context

/**
 * The set of work nudges currently awaiting acknowledgement.
 *
 * One store drives BOTH surfaces — the single coalesced tray notification and
 * the in-app banner — so ticking a nudge in either place removes it from the
 * other. Backed by SharedPreferences because the alarm receiver runs in a bare
 * broadcast context (no ViewModel, no DataStore await).
 *
 * Stored as a CSV of "kind:firedAtMillis" entries, newest last.
 */
object PendingNudges {
    private const val PREFS = "pending_nudges"
    private const val KEY = "pending"

    // Nudge kinds. Order here is the display order.
    const val STAND = "stand"
    const val SIT = "sit"
    const val MOVE = "move"
    const val WATER = "water"
    const val SNACK = "snack"
    const val EYE = "eye"

    data class Nudge(val kind: String, val firedAt: Long, val detail: String = "")

    /** Human copy for each kind; [detail] carries the exercise name for snacks. */
    fun title(n: Nudge): String = when (n.kind) {
        STAND -> "Stand up"
        SIT -> "Sit down"
        MOVE -> if (n.detail.isNotBlank()) n.detail else "Move for 2 minutes"
        WATER -> "Drink some water"
        SNACK -> if (n.detail.isNotBlank()) "Exercise snack: ${n.detail}" else "Exercise snack"
        EYE -> "Look 20 ft away for 20 seconds"
        else -> "Take a break"
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Nudge> =
        (prefs(context).getString(KEY, "") ?: "")
            .split("|").filter { it.isNotBlank() }
            .mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size < 2) null
                else Nudge(parts[0], parts[1].toLongOrNull() ?: 0L,
                    parts.getOrNull(2)?.replace("\u241F", ":") ?: "")
            }
            .sortedBy { KIND_ORDER.indexOf(it.kind) }

    private val KIND_ORDER = listOf(STAND, SIT, MOVE, WATER, SNACK, EYE)

    private fun save(context: Context, list: List<Nudge>) {
        prefs(context).edit().putString(KEY, list.joinToString("|") {
            "${it.kind}:${it.firedAt}:${it.detail.replace(":", "\u241F")}"
        }).apply()
    }

    /** Adds a nudge (replacing any earlier one of the same kind — no stacking). */
    fun add(context: Context, kind: String, detail: String = "") {
        val list = all(context).filterNot { it.kind == kind } +
            Nudge(kind, System.currentTimeMillis(), detail)
        // Sit and stand are mutually exclusive: a new posture prompt supersedes.
        val cleaned = if (kind == STAND) list.filterNot { it.kind == SIT }
                      else if (kind == SIT) list.filterNot { it.kind == STAND }
                      else list
        save(context, cleaned)
    }

    fun remove(context: Context, kind: String) {
        save(context, all(context).filterNot { it.kind == kind })
    }

    fun clear(context: Context) = save(context, emptyList())

    fun isEmpty(context: Context) = all(context).isEmpty()
}
