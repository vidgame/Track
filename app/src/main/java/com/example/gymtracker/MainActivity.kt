package com.example.gymtracker

import kotlinx.coroutines.Dispatchers

import androidx.lifecycle.lifecycleScope

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.*

internal const val EXTRA_OPEN_TIMER_SCREEN = "com.example.gymtracker.OPEN_TIMER_SCREEN"
internal const val EXTRA_OPEN_PEDOMETER_SCREEN = "com.example.gymtracker.OPEN_PEDOMETER_SCREEN"

// --- MAIN ACTIVITY ---
class MainActivity : ComponentActivity() {
    private val prefs by lazy { appPrefs() }
    private val openTimerScreenRequests = MutableStateFlow(0)
    private val openPedometerScreenRequests = MutableStateFlow(0)
    private lateinit var healthConnectPermissionLauncher: ActivityResultLauncher<Set<String>>
    private var pendingHealthConnectPermissions: Set<String> = emptySet()
    private var healthConnectRequestInFlight = false
    private var healthConnectRequestedAtMs = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Langue choisie dans l'app (Paramètres › Langue) pour les ressources Android.
        applyOverrideConfiguration(appLanguageConfiguration(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Lit le choix de l'utilisateur hors du fil principal ; la collecte reste coupée d'ici là.
        lifecycleScope.launch(Dispatchers.IO) { CrashReporting.applySavedChoice(applicationContext) }
        lifecycleScope.launch(Dispatchers.IO) { forgetAdminGithubToken(applicationContext) }
        if (BuildConfig.DEBUG) {
            // Debug builds log disk access on the main thread (reads during composition, commits…).
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyLog().build()
            )
        }
        // Match the launch theme: present content without a preview/reveal animation.
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        TimerManager.restore(this)
        if (intent?.getBooleanExtra(EXTRA_OPEN_TIMER_SCREEN, false) == true) {
            openTimerScreenRequests.value += 1
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_PEDOMETER_SCREEN, false) == true) {
            openPedometerScreenRequests.value += 1
        }
        healthConnectPermissionLauncher = registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            healthConnectRequestInFlight = false
            val refused = pendingHealthConnectPermissions - granted
            pendingHealthConnectPermissions = emptySet()
            // Après deux refus, Android répond aussitôt sans rien afficher : le bouton doit alors mener aux réglages.
            val silent = android.os.SystemClock.elapsedRealtime() - healthConnectRequestedAtMs < 700
            if (refused.isNotEmpty() && silent) openHealthConnectSettings()
            PedometerManager.stop()
            PedometerManager.start(this, prefs, ::requestHealthConnectPermissions)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK)
        )
        // Ask for notifications from the notification controls, once the UI is
        // visible. A system permission window must not precede our first frame.
        scheduleDailyStepNotification(this, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        val db = openWorkoutDatabase(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = DarkBg, surface = CardBg, primary = NeonBlue, onBackground = TextWhite)) {
                val viewModel: GymViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = GymViewModel(db.workoutDao(), prefs, applicationContext.installedAppVersionCompat(), mediaContext = applicationContext) as T
                })
                // Consume system/IME insets once; nested Scaffolds inherit the safe area.
                Box(Modifier.fillMaxSize().background(DarkBg).safeDrawingPadding()) {
                    GymApp(viewModel, openTimerScreenRequests, openPedometerScreenRequests)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_TIMER_SCREEN, false)) {
            openTimerScreenRequests.value += 1
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_PEDOMETER_SCREEN, false)) {
            openPedometerScreenRequests.value += 1
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        PedometerManager.stop()
    }

    override fun onStart() {
        super.onStart()
        scheduleDailyStepNotification(this, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        PedometerManager.start(this, prefs, ::requestHealthConnectPermissions)
    }

    override fun onStop() {
        super.onStop()
        PedometerManager.stop()
    }

    private fun requestHealthConnectPermissions(permissions: Set<String>) {
        if (permissions.isEmpty()) return
        pendingHealthConnectPermissions = permissions
    }

    fun triggerHealthConnectPermissionRequest() {
        val permissions = pendingHealthConnectPermissions.ifEmpty { PedometerManager.missingPermissions.value }
        if (permissions.isEmpty()) return
        pendingHealthConnectPermissions = permissions
        launchPendingHealthConnectPermissionsIfNeeded(force = true)
    }

    fun requestBackgroundStepReadPermission() {
        pendingHealthConnectPermissions = setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        )
        launchPendingHealthConnectPermissionsIfNeeded(force = true)
    }

    private fun launchPendingHealthConnectPermissionsIfNeeded(force: Boolean = false) {
        if (pendingHealthConnectPermissions.isEmpty() || healthConnectRequestInFlight) return
        if (!force && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        healthConnectRequestInFlight = true
        healthConnectRequestedAtMs = android.os.SystemClock.elapsedRealtime()
        val permissionsToRequest = pendingHealthConnectPermissions
        try {
            healthConnectPermissionLauncher.launch(permissionsToRequest)
        } catch (e: Exception) {
            healthConnectRequestInFlight = false
            openHealthConnectSettings()
        }
    }

    /** L'accueil de Santé Connect, avec le chemin à suivre : Android n'ouvre pas directement les autorisations d'une application. */
    private fun openHealthConnectSettings() {
        val opened = runCatchingCancellable { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }.isSuccess
        if (!opened) runCatchingCancellable {
            startActivity(HealthConnectClient.getHealthConnectManageDataIntent(this, "com.google.android.apps.healthdata"))
        }
        val path = if (PedometerManager.historyLocked.value) tr("Autorisations des applications › Track › Accès supplémentaires : active « Accéder aux anciennes données ».")
            else tr("Autorisations des applications › Track : autorise les pas.")
        android.widget.Toast.makeText(applicationContext, path, android.widget.Toast.LENGTH_LONG).show()
    }
}
