package com.screentime.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(
    hasUsageAccess: Boolean,
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onBack: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Setup & permissions") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "This app keeps a lifetime record of your screen time. It needs a few permissions to work reliably.",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            item {
                PermissionCard(
                    title = "Usage Access",
                    description = "Required. Lets the app read which apps were used and when. Without this, no usage can be recorded.",
                    granted = hasUsageAccess,
                    buttonLabel = if (hasUsageAccess) "Open settings" else "Grant Usage Access",
                    onClick = onOpenUsageAccess
                )
            }

            item {
                PermissionCard(
                    title = "Notifications",
                    description = "Used for a quiet, low-priority persistent notification so Android lets the tracker run continuously.",
                    granted = hasNotificationPermission,
                    buttonLabel = if (hasNotificationPermission) "Notification allowed" else "Allow notifications",
                    onClick = {
                        if (hasNotificationPermission) onOpenAppSettings() else onRequestNotificationPermission()
                    }
                )
            }

            item {
                PermissionCard(
                    title = "Battery optimization exemption",
                    description = "Recommended. Prevents Android from stopping background sync. The app still uses WorkManager as a backup.",
                    granted = isIgnoringBatteryOptimizations,
                    buttonLabel = if (isIgnoringBatteryOptimizations) "Exemption granted" else "Allow background use",
                    onClick = onOpenBatterySettings
                )
            }

            item {
                ManufacturerCard(onOpenAppSettings = onOpenAppSettings)
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Privacy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "No network permission. No analytics. No accounts. All data stays on this phone and is only exported if you choose to export a backup.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (granted) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.padding(horizontal = 6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (granted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (granted) "Status: granted" else "Status: missing / revoked",
                style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (granted) {
                OutlinedButton(onClick = onClick) { Text(buttonLabel) }
            } else {
                Button(onClick = onClick) { Text(buttonLabel) }
            }
        }
    }
}

@Composable
private fun ManufacturerCard(onOpenAppSettings: () -> Unit) {
    val manufacturer = Build.MANUFACTURER.orEmpty()
    val model = Build.MODEL.orEmpty()
    val hint = manufacturerHint(manufacturer)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Device-specific note", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Detected device: $manufacturer $model (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = hint, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = onOpenAppSettings) { Text("Open app settings") }
        }
    }
}

private fun manufacturerHint(manufacturer: String): String {
    val m = manufacturer.lowercase()
    return when {
        m.contains("nothing") ->
            "On Nothing OS, also check: Settings > Apps > Screen Time > Battery > Allow background usage (or Unrestricted). " +
                "If background activity is still limited, open Settings > Battery > Background usage limits and make sure Screen Time is not restricted. " +
                "After a Force stop, Android will not restart the app until you open it again."
        m.contains("samsung") ->
            "On Samsung devices, check Settings > Apps > Screen Time > Battery and set it to Unrestricted. " +
                "Also check Settings > Battery > Background usage limits and remove the app from Sleeping apps/Deep sleeping apps."
        m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ->
            "On Xiaomi/MIUI devices, enable Autostart for Screen Time and set Battery saver to No restrictions. " +
                "Also lock the app in Recents if available."
        m.contains("huawei") || m.contains("honor") ->
            "On Huawei/Honor devices, enable Launch manually / Auto-launch and set battery management to allow background activity."
        m.contains("oneplus") || m.contains("oppo") || m.contains("realme") ->
            "On OnePlus/Oppo/Realme devices, set Battery optimization to Don't optimize and allow background activity / auto-launch for Screen Time."
        else ->
            "If your device has a vendor battery manager, allow Screen Time to run in the background and disable any per-app battery restriction. " +
                "After a Force stop, Android will not restart the app until you open it again."
    }
}
