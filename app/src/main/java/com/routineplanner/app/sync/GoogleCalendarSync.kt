package com.routineplanner.app.sync

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.util.DateTime
import com.google.api.services.calendar.Calendar
import com.google.api.services.calendar.CalendarScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections

/**
 * Read-only Google Calendar integration.
 *
 * SETUP REQUIRED (cannot live in code):
 *   1. Create a Google Cloud project, enable the Google Calendar API.
 *   2. Configure an OAuth consent screen (add your account as a test user
 *      while unverified).
 *   3. Register an Android OAuth client with this app's package name
 *      (com.routineplanner.app) and your signing certificate SHA-1.
 * Until that is done, sign-in will simply fail and the app reports
 * "not connected" — nothing crashes.
 *
 * This layer is deliberately read-only: it fetches events for display. It
 * never creates, edits, or deletes Google events, so it cannot corrupt a real
 * calendar. Two-way export is intentionally not implemented here.
 */
/** A user's calendar (for the include/exclude picker). */
data class CalendarInfo(
    val id: String,
    val name: String,
    val primary: Boolean
)

/** Result of a fetch attempt, carrying status so the UI can show what happened. */
sealed class SyncResult {
    data class Success(val events: List<ExternalEvent>) : SyncResult()
    object NotConnected : SyncResult()
    object NoScope : SyncResult()       // signed in but calendar scope not granted
    data class Error(val message: String) : SyncResult()
}

object GoogleCalendarSync {

    private const val APP_NAME = "Chronos"

    /** True if a Google account is currently signed in with calendar access. */
    fun isConnected(context: Context): Boolean {
        return try {
            val account = GoogleSignIn.getLastSignedInAccount(context)
            account != null && GoogleSignIn.hasPermissions(
                account, Scope(CalendarScopes.CALENDAR_READONLY))
        } catch (e: Throwable) {
            false
        }
    }

    /** Signed in at all, regardless of whether calendar scope was granted. */
    fun isSignedIn(context: Context): Boolean = try {
        GoogleSignIn.getLastSignedInAccount(context) != null
    } catch (e: Throwable) { false }

    fun signedInEmail(context: Context): String? = try {
        GoogleSignIn.getLastSignedInAccount(context)?.email
    } catch (e: Throwable) { null }

    /** Sign-in options requesting read-only calendar scope. */
    fun signInOptions(): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(CalendarScopes.CALENDAR_READONLY))
            .build()

    private fun calendarClient(context: Context): Calendar? {
        return try {
            val account = GoogleSignIn.getLastSignedInAccount(context)?.account ?: return null
            val credential = GoogleAccountCredential.usingOAuth2(
                context, Collections.singleton(CalendarScopes.CALENDAR_READONLY))
            credential.selectedAccount = account
            Calendar.Builder(
                com.google.api.client.http.javanet.NetHttpTransport(),
                com.google.api.client.json.gson.GsonFactory.getDefaultInstance(),
                credential
            ).setApplicationName(APP_NAME).build()
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * Fetch events between [from] and [to] (inclusive), returning a [SyncResult]
     * that distinguishes "not connected", "no scope", a real error (with
     * message), or success. This makes failures visible instead of looking like
     * "no events".
     */
    /** List the user's calendars for the include/exclude picker. Empty on failure. */
    suspend fun listCalendars(context: Context): List<CalendarInfo> =
        withContext(Dispatchers.IO) {
            val service = calendarClient(context) ?: return@withContext emptyList()
            try {
                service.calendarList().list().execute().items.orEmpty().map {
                    CalendarInfo(
                        id = it.id ?: "primary",
                        name = it.summaryOverride ?: it.summary ?: (it.id ?: "Calendar"),
                        primary = it.isPrimary == true
                    )
                }.sortedWith(compareByDescending<CalendarInfo> { it.primary }.thenBy { it.name.lowercase() })
            } catch (e: Throwable) {
                emptyList()
            }
        }

    /**
     * Fetch events between [from] and [to] (inclusive). If [includeCalendarIds]
     * is non-null, only those calendars are read; if null, all are read.
     */
    suspend fun fetchEventsResult(
        context: Context, from: LocalDate, to: LocalDate,
        includeCalendarIds: Set<String>? = null
    ): SyncResult =
        withContext(Dispatchers.IO) {
            if (!isSignedIn(context)) return@withContext SyncResult.NotConnected
            if (!isConnected(context)) return@withContext SyncResult.NoScope
            val service = calendarClient(context)
                ?: return@withContext SyncResult.Error("Could not create calendar client")
            try {
                val zone = ZoneId.systemDefault()
                val timeMin = DateTime(from.atStartOfDay(zone).toInstant().toEpochMilli())
                val timeMax = DateTime(to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())

                // Enumerate ALL the user's calendars (primary, shared, subscribed,
                // holidays, birthdays, etc.) rather than only "primary".
                val calendars = try {
                    service.calendarList().list().execute().items.orEmpty()
                } catch (e: Throwable) {
                    emptyList()
                }
                val calMeta: List<Triple<String, String, Long?>> =
                    if (calendars.isEmpty()) listOf(Triple("primary", "Calendar", null))
                    else calendars
                        .filter { includeCalendarIds == null || (it.id ?: "primary") in includeCalendarIds }
                        .map {
                            val argb = runCatching {
                                it.backgroundColor?.let { hex ->
                                    (0xFF000000L or hex.removePrefix("#").toLong(16))
                                }
                            }.getOrNull()
                            Triple((it.id ?: "primary"), (it.summaryOverride ?: it.summary ?: "Calendar"), argb)
                        }

                val mapped = mutableListOf<ExternalEvent>()
                for ((calId, calName, calColor) in calMeta) {
                    // Page through results so the wide (15-month) window isn't
                    // truncated at the default page size.
                    var pageToken: String? = null
                    var guard = 0
                    do {
                        val events = try {
                            service.events().list(calId)
                                .setTimeMin(timeMin)
                                .setTimeMax(timeMax)
                                .setOrderBy("startTime")
                                .setSingleEvents(true)
                                .setMaxResults(2500)
                                .setPageToken(pageToken)
                                .execute()
                        } catch (e: Throwable) {
                            null
                        } ?: break
                        events.items.orEmpty().forEach { ev ->
                            val startDt = ev.start ?: return@forEach
                            val allDay = startDt.date != null
                            val date: LocalDate
                            val startMin: Int?
                            if (allDay) {
                                date = LocalDate.parse(startDt.date.toStringRfc3339().take(10))
                                startMin = null
                            } else {
                                if (startDt.dateTime == null) return@forEach
                                val ldt = java.time.Instant.ofEpochMilli(startDt.dateTime.value).atZone(zone)
                                date = ldt.toLocalDate()
                                startMin = ldt.hour * 60 + ldt.minute
                            }
                            val endMin = if (allDay) null else ev.end?.dateTime?.let {
                                val ldt = java.time.Instant.ofEpochMilli(it.value).atZone(zone)
                                ldt.hour * 60 + ldt.minute
                            }
                            mapped.add(ExternalEvent(
                                id = (ev.id ?: "${calId}_${ev.hashCode()}"),
                                title = ev.summary ?: "(busy)",
                                date = date,
                                startMinute = startMin,
                                endMinute = endMin,
                                allDay = allDay,
                                location = ev.location,
                                source = calName,
                                sourceColorArgb = calColor,
                                htmlLink = ev.htmlLink
                            ))
                        }
                        pageToken = events.nextPageToken
                        guard++
                    } while (!pageToken.isNullOrBlank() && guard < 20)
                }
                SyncResult.Success(mapped.sortedWith(compareBy({ it.date }, { it.startMinute ?: -1 })))
            } catch (e: com.google.android.gms.auth.UserRecoverableAuthException) {
                SyncResult.Error("Permission needed: ${e.message}")
            } catch (e: Throwable) {
                SyncResult.Error(e.message ?: e.javaClass.simpleName)
            }
        }

    /** Back-compat convenience: events only, empty on any non-success. */
    suspend fun fetchEvents(context: Context, from: LocalDate, to: LocalDate): List<ExternalEvent> =
        when (val r = fetchEventsResult(context, from, to)) {
            is SyncResult.Success -> r.events
            else -> emptyList()
        }
}
