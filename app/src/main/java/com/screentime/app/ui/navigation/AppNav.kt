package com.screentime.app.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.screentime.app.ui.MainUiState
import com.screentime.app.ui.MainViewModel
import com.screentime.app.ui.screens.DetailScreen
import com.screentime.app.ui.screens.MainScreen
import com.screentime.app.ui.screens.PermissionsScreen
import java.net.URLDecoder
import java.net.URLEncoder

object Routes {
    const val MAIN = "main"
    const val PERMISSIONS = "permissions"
    const val DETAIL = "detail/{packageName}"

    fun detail(packageName: String): String {
        val encoded = URLEncoder.encode(packageName, Charsets.UTF_8.name())
        return "detail/$encoded"
    }
}

@Composable
fun AppNav(
    uiState: MainUiState,
    viewModel: MainViewModel,
    hasUsageAccess: Boolean,
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val navController = rememberNavController()
    var didAutoOpenPermissions by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(hasUsageAccess, uiState.isLoading, didAutoOpenPermissions) {
        if (!didAutoOpenPermissions && !uiState.isLoading && !hasUsageAccess) {
            didAutoOpenPermissions = true
            navController.navigate(Routes.PERMISSIONS) {
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.MAIN,
        enterTransition = {
            slideInHorizontally(animationSpec = tween(220)) { it / 6 } + fadeIn(
                animationSpec = tween(
                    180
                )
            )
        },
        exitTransition = { fadeOut(animationSpec = tween(120)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = {
            slideOutHorizontally(animationSpec = tween(220)) { it / 6 } + fadeOut(
                animationSpec = tween(
                    180
                )
            )
        }
    ) {
        composable(Routes.MAIN) {
            MainScreen(
                uiState = uiState,
                hasUsageAccess = hasUsageAccess,
                hasNotificationPermission = hasNotificationPermission,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                onRefresh = { viewModel.refresh(requestedByUser = true) },
                onAutoRefresh = { viewModel.refresh(requestedByUser = false) },
                onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) { launchSingleTop = true } },
                onOpenApp = { packageName ->
                    viewModel.loadDetail(packageName)
                    navController.navigate(Routes.detail(packageName))
                },
                onExport = onExport,
                onImport = onImport
            )
        }
        composable(Routes.PERMISSIONS) {
            PermissionsScreen(
                hasUsageAccess = hasUsageAccess,
                hasNotificationPermission = hasNotificationPermission,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                onBack = { navController.popBackStack() },
                onOpenUsageAccess = onOpenUsageAccess,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenBatterySettings = onOpenBatterySettings,
                onOpenAppSettings = onOpenAppSettings
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("packageName") { type = NavType.StringType })
        ) { backStackEntry ->
            val encoded = backStackEntry.arguments?.getString("packageName").orEmpty()
            val packageName = URLDecoder.decode(encoded, Charsets.UTF_8.name())
            val detailState by viewModel.detailState.collectAsStateWithLifecycle()
            LaunchedEffect(packageName) {
                if (detailState.packageName != packageName) {
                    viewModel.loadDetail(packageName)
                }
            }
            DetailScreen(
                state = detailState,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
