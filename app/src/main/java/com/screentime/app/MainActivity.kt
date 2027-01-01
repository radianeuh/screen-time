package com.screentime.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentime.app.service.TrackingService
import com.screentime.app.ui.MainViewModel
import com.screentime.app.ui.navigation.AppNav
import com.screentime.app.ui.theme.ScreenTimeTheme
import com.screentime.app.worker.SyncScheduler

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SyncScheduler.schedule(this)
        TrackingService.start(this)

        setContent {
            ScreenTimeTheme {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var hasNotificationPermission by remember {
                    mutableStateOf(checkNotificationPermission())
                }
                var isIgnoringBatteryOptimizations by remember {
                    mutableStateOf(checkBatteryOptimization())
                }

                val notificationLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {
                    hasNotificationPermission = checkNotificationPermission()
                }

                val exportLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/octet-stream")
                ) { uri ->
                    if (uri != null) {
                        viewModel.exportBackup(uri) { result ->
                            val msg =
                                if (result.isSuccess) "Backup exported" else "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }

                val importLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.importBackup(uri) { result ->
                            val msg =
                                if (result.isSuccess) "Backup imported" else "Import failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasNotificationPermission = checkNotificationPermission()
                            isIgnoringBatteryOptimizations = checkBatteryOptimization()
                            viewModel.refresh(requestedByUser = false)
                            SyncScheduler.schedule(context)
                            TrackingService.start(context)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                AppNav(
                    uiState = uiState,
                    viewModel = viewModel,
                    hasUsageAccess = uiState.hasUsageAccess,
                    hasNotificationPermission = hasNotificationPermission,
                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenUsageAccess = {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    },
                    onOpenBatterySettings = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        try {
                            startActivity(intent)
                        } catch (_: Exception) {
                            try {
                                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            } catch (_: Exception) {
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:$packageName")
                                })
                            }
                        }
                    },
                    onOpenAppSettings = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        startActivity(intent)
                    },
                    onExport = { exportLauncher.launch("screen-time-backup.db") },
                    onImport = {
                        importLauncher.launch(
                            arrayOf(
                                "application/octet-stream",
                                "application/x-sqlite3",
                                "application/json",
                                "*/*"
                            )
                        )
                    }
                )
            }
        }
    }

    private fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun checkBatteryOptimization(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        return pm.isIgnoringBatteryOptimizations(packageName)
    }
}
