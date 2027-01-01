package com.screentime.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.screentime.app.data.db.AppUsageSummary
import com.screentime.app.ui.MainUiState
import com.screentime.app.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    uiState: MainUiState,
    hasUsageAccess: Boolean,
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onRefresh: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenApp: (String) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var lastOpenAt by remember { mutableStateOf(0L) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    var wasImeVisible by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scrolling = listState.isScrollInProgress
    val topBlur by animateDpAsState(
        targetValue = if (scrolling) 4.dp else 0.dp,
        animationSpec = if (scrolling) androidx.compose.animation.core.tween(durationMillis = 80) else androidx.compose.animation.core.tween(durationMillis = 220),
        label = "scroll-blur"
    )

    LaunchedEffect(searchActive) {
        if (searchActive) {
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            searchQuery = ""
        }
    }

    LaunchedEffect(imeVisible, searchActive) {
        if (searchActive) {
            if (wasImeVisible && !imeVisible) {
                searchActive = false
            }
            wasImeVisible = imeVisible
        } else {
            wasImeVisible = false
        }
    }

    val filteredSummaries = remember(uiState.summaries, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) uiState.summaries
        else uiState.summaries.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.animation.AnimatedContent(
                        targetState = searchActive,
                        label = "search-title"
                    ) { active ->
                        if (active) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                                placeholder = { Text("Search app or package") },
                                singleLine = true
                            )
                        } else {
                            Text("Screen Time")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = {
                        if (searchActive) {
                            searchActive = false
                            keyboardController?.hide()
                        } else {
                            searchActive = true
                        }
                    }) {
                        androidx.compose.animation.AnimatedContent(targetState = searchActive, label = "search-icon") { active ->
                            Icon(
                                imageVector = if (active) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = if (active) "Close search" else "Search"
                            )
                        }
                    }
                    IconButton(onClick = onOpenPermissions) {
                        Icon(Icons.Filled.Settings, contentDescription = "Permissions")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Export backup") },
                                onClick = {
                                    menuOpen = false
                                    onExport()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Import backup") },
                                onClick = {
                                    menuOpen = false
                                    onImport()
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().blur(topBlur),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    StatusCard(
                        uiState = uiState,
                        hasUsageAccess = hasUsageAccess,
                        hasNotificationPermission = hasNotificationPermission,
                        isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                        onOpenPermissions = onOpenPermissions
                    )
                }

                if (!hasUsageAccess) {
                    item {
                        MissingPermissionCard(onOpenPermissions = onOpenPermissions)
                    }
                }

                if (filteredSummaries.isEmpty() && !uiState.isLoading) {
                    item {
                        EmptyStateCard(hasUsageAccess = hasUsageAccess)
                    }
                }

                items(filteredSummaries, key = { it.packageName }) { app ->
                    AppUsageRow(
                        app = app,
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (now - lastOpenAt < 600L) return@AppUsageRow
                            lastOpenAt = now
                            onOpenApp(app.packageName)
                        }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusCard(
    uiState: MainUiState,
    hasUsageAccess: Boolean,
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onOpenPermissions: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Lifetime usage",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Total time: " + FormatUtils.formatDuration(uiState.summaries.sumOf { it.totalMs }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Tracking started: " + (uiState.trackingStartedMs?.let { FormatUtils.formatDateTime(it) }
                    ?: "Not started yet"),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Last sync: " + (uiState.lastSyncMs?.let { FormatUtils.formatDateTime(it) } ?: "Never"),
                style = MaterialTheme.typography.bodyMedium
            )
            if (uiState.error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            val missing = buildList {
                if (!hasUsageAccess) add("Usage access")
                if (!hasNotificationPermission) add("Notifications")
                if (!isIgnoringBatteryOptimizations) add("Battery optimization exemption")
            }
            if (missing.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Missing: ${missing.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun MissingPermissionCard(onOpenPermissions: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPermissions),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Usage access is required",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Grant Usage Access so the app can read screen time history. Tap to open setup.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun EmptyStateCard(hasUsageAccess: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = if (hasUsageAccess) {
                    "No usage recorded yet. Use some apps, then pull down to refresh."
                } else {
                    "No data yet. Grant Usage Access, then pull down to refresh."
                },
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun AppUsageRow(app: AppUsageSummary, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(iconPath = app.iconPath, label = app.label)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!app.isInstalled) {
                    Text(
                        text = "Uninstalled",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = FormatUtils.formatDuration(app.totalMs),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private object IconCache {
    private val cache = object : LinkedHashMap<String, ImageBitmap?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap?>?): Boolean = size > 128
    }

    @Synchronized
    fun getCached(path: String): ImageBitmap? {
        if (cache.containsKey(path)) return cache[path]
        return null
    }

    @Synchronized
    fun has(path: String): Boolean = cache.containsKey(path)

    @Synchronized
    fun put(path: String, value: ImageBitmap?) {
        cache[path] = value
    }
}

@Composable
fun AppIcon(iconPath: String?, label: String, modifier: Modifier = Modifier.size(44.dp)) {
    val bitmap by produceState<ImageBitmap?>(initialValue = iconPath?.let {
        if (IconCache.has(it)) IconCache.getCached(
            it
        ) else null
    }, key1 = iconPath) {
        if (iconPath == null) {
            value = null
        } else {
            val cached = if (IconCache.has(iconPath)) IconCache.getCached(iconPath) else null
            if (IconCache.has(iconPath)) {
                value = cached
            } else {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = BitmapFactory.Options()
                            .apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
                        BitmapFactory.decodeFile(iconPath, opts)?.asImageBitmap()
                    }.getOrNull()
                }
                IconCache.put(iconPath, decoded)
                value = decoded
            }
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = label,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = label.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}
