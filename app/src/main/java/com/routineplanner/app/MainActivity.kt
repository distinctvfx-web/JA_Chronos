package com.routineplanner.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.routineplanner.app.ui.PlannerApp
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.ui.theme.RoutinePlannerTheme
import com.routineplanner.app.ui.theme.ThemeMode
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val appVm: PlannerViewModel by viewModels()

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* no-op */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ── Why this order matters (the black-flash fix) ──
        // The XML theme is chosen by the SYSTEM's dark mode, but Chronos picks its
        // own theme in-app. Run the app dark while the system is light and the
        // window is a LIGHT-parented theme with a light windowBackground.
        //
        // With enableEdgeToEdge() the window is translucent, and with
        // adjustNothing the window does NOT resize for the keyboard. So when the
        // IME animates (or a scroll triggers relayout), the compositor briefly
        // shows the region the app hasn't painted — and on a translucent,
        // edge-to-edge window that region composites BLACK.
        //
        // Compose-level backgrounds can't fix this: the flash happens outside the
        // Compose surface. The window itself must be opaque and correctly coloured
        // BEFORE the first frame, and the system bars must be told which style to
        // use based on OUR theme, not the system's.
        val cached = com.routineplanner.app.data.SettingsStore.cachedThemeName(this)
        val startDark = when (cached) {
            "DARK" -> true
            "LIGHT" -> false
            else -> (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        val bg = if (startDark) 0xFF121211.toInt() else 0xFFF7F7F5.toInt()

        // Drive the system-bar scrims from OUR theme (the no-arg overload assumes
        // the system's, which is exactly the mismatch above).
        enableEdgeToEdge(
            statusBarStyle = if (startDark)
                androidx.activity.SystemBarStyle.dark(bg)
            else androidx.activity.SystemBarStyle.light(bg, bg),
            navigationBarStyle = if (startDark)
                androidx.activity.SystemBarStyle.dark(bg)
            else androidx.activity.SystemBarStyle.light(bg, bg))

        // Opaque window + a matching background drawable: nothing can composite
        // through to black during an IME animation or relayout.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bg))
        window.setFormat(android.graphics.PixelFormat.OPAQUE)
        // Belt and braces: the decor view itself is painted too, so even the
        // region outside our content is the right colour mid-animation.
        window.decorView.setBackgroundColor(bg)

        // ── The remaining flash: IME show/hide transitions ──
        // Moving focus between two text fields (e.g. pressing Enter at the start
        // of a task: the old field blurs, a new one requests focus) makes the IME
        // HIDE and re-SHOW. With adjustNothing the window never resizes, so each
        // transition briefly exposes the region under the keyboard — which
        // composites black on an edge-to-edge window.
        //
        // Painting that region is the fix. We can't use adjustResize (it caused the
        // list to jump, which is why adjustNothing was chosen), so instead we let
        // the IME animate over a window whose *content view* is itself opaque and
        // full-height — there is then nothing unpainted for the compositor to show.
        window.decorView.setWillNotDraw(false)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        findViewById<android.view.View>(android.R.id.content)?.setBackgroundColor(bg)

        // Ask for notification permission on Android 13+ (Tiramisu).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        handlePlannerIntent(intent)

        setContent {
            // ONE ViewModel. hiltViewModel() here created a SECOND instance
            // alongside `by viewModels()` above — duplicating every StateFlow, the
            // init block, and all the launch-time maintenance passes (and the two
            // could disagree, e.g. the window was painted from one while the UI
            // read the other).
            val vm: PlannerViewModel = appVm
            val themeMode by vm.themeMode.collectAsState()

            // The theme can change at RUNTIME (Settings → Appearance). Repaint the
            // window/decor to match, or switching to dark leaves a light window
            // behind the app — which flashes on the next IME animation.
            val dark = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            // Repaint for a RUNTIME theme change only — and only when it actually
            // changes (LaunchedEffect(dark), not every recomposition).
            //
            // Deliberately does NOT call enableEdgeToEdge() again: that rewrites
            // window attributes, and every such write forces WindowManager to
            // re-lay-out the window, which is what flashed. Bar icon appearance is
            // set through the insets controller, which does not relayout.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val c = if (dark) 0xFF121211.toInt() else 0xFFF7F7F5.toInt()
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(c))
                window.decorView.setBackgroundColor(c)
                findViewById<android.view.View>(android.R.id.content)
                    ?.setBackgroundColor(c)
                androidx.core.view.WindowCompat
                    .getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
            }

            RoutinePlannerTheme(themeMode = themeMode) {
                PlannerApp(
                    vm = vm,
                    themeMode = themeMode,
                    onCycleTheme = {
                        val next = when (themeMode) {
                            ThemeMode.SYSTEM -> ThemeMode.LIGHT
                            ThemeMode.LIGHT -> ThemeMode.DARK
                            ThemeMode.DARK -> ThemeMode.SYSTEM
                        }
                        vm.setTheme(next)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePlannerIntent(intent)
    }

    /** Open the planner if the launching intent came from the weekly nudge. */
    private fun handlePlannerIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(
                com.routineplanner.app.notification.Notifier.EXTRA_OPEN_PLANNER, false) == true) {
            val nextWeek = intent.getBooleanExtra(
                com.routineplanner.app.notification.Notifier.EXTRA_PLAN_NEXT_WEEK, false)
            appVm.requestOpenPlanner(jumpToNextWeek = nextWeek)
        }
    }
}
