package com.routineplanner.app.ui.theme

import androidx.compose.ui.graphics.Color

// Light mode is built on a clean, modern baseline: a very light cool-grey
// background with crisp WHITE cards floating on it (soft shadows do the
// separating, not heavy tints), muted grey secondary text, and one confident
// accent. This is intentionally distinct from dark mode's tinted-grey surfaces.

// ── Light ──
val LightBackground = Color(0xFFEAEDF2)         // slightly deeper cool grey (more card separation)
val LightSurface = Color(0xFFFFFFFF)            // crisp white cards
val LightSurfaceVariant = Color(0xFFE7EAF0)     // chips / secondary fills
val LightOnBackground = Color(0xFF111317)       // deeper near-black ink
val LightOnSurfaceVariant = Color(0xFF5A616B)   // slightly darker slate (more contrast)
val LightOutline = Color(0xFFD6DAE1)            // hairline borders
val LightPrimary = Color(0xFF1366E0)            // confident blue accent
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFD7E6FD)
val LightOnPrimaryContainer = Color(0xFF0A2E66)
val LightSecondaryContainer = Color(0xFFDCEAFE)  // light blue (selection/popups)
val LightOnSecondaryContainer = Color(0xFF0A2E66)
val LightTertiaryContainer = Color(0xFFE6EEFC)   // blue family
val LightOnTertiaryContainer = Color(0xFF0A2E66)

// ── Dark ──
// Lifted off pure black to a warm dark grey so surfaces read as elevated panels
// rather than voids; text is brightened for vibrancy. The accent is the app's
// cyan, and secondary/tertiary containers are tinted with that same cyan so
// popups and the nav highlight stay consistent (no stray green).
val DarkBackground = Color(0xFF16181C)          // darker grey bg (punchier)
val DarkSurface = Color(0xFF2B2F36)             // cards: clearly lighter than bg
val DarkSurfaceVariant = Color(0xFF3E434C)      // secondary fills / chips
val DarkOnBackground = Color(0xFFFAFBFC)         // brighter near-white text
val DarkOnSurfaceVariant = Color(0xFFCED4DC)    // brighter secondary text
val DarkOutline = Color(0xFF5A606A)
val DarkPrimary = Color(0xFF35C9D6)             // vibrant cyan accent (UNCHANGED)
val DarkOnPrimary = Color(0xFF002F35)
val DarkPrimaryContainer = Color(0xFF14525A)    // cyan-tinted container (unchanged)
val DarkOnPrimaryContainer = Color(0xFFB4ECF3)
val DarkSecondaryContainer = Color(0xFF1E4D54)  // cyan (NOT green) for selected/popup
val DarkOnSecondaryContainer = Color(0xFFB4ECF3)
val DarkTertiaryContainer = Color(0xFF2A5258)
val DarkOnTertiaryContainer = Color(0xFFB4ECF3)
