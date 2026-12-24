package com.micov.wxxyshall.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.micov.wxxyshall.MainActivity
import com.micov.wxxyshall.ui.components.AppIcons
import com.micov.wxxyshall.ui.components.MainTabPager
import com.micov.wxxyshall.ui.screens.AboutScreen
import com.micov.wxxyshall.ui.screens.AddRoomScreen
import com.micov.wxxyshall.ui.screens.CampusCardScreen
import com.micov.wxxyshall.ui.screens.DashboardScreen
import com.micov.wxxyshall.ui.screens.LoginScreen
import com.micov.wxxyshall.ui.screens.OrderDetailScreen
import com.micov.wxxyshall.ui.screens.OrdersScreen
import com.micov.wxxyshall.ui.screens.ReadingTableScreen
import com.micov.wxxyshall.ui.screens.RechargeScreen
import com.micov.wxxyshall.ui.screens.RoomDetailScreen
import com.micov.wxxyshall.ui.screens.SettingsScreen
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "dashboard"
    const val DASHBOARD = "dashboard"
    const val ORDERS = "orders"
    const val CAMPUS_CARD = "campus-card"
    const val SETTINGS = "settings"
    const val ROOM = "room?campus={campus}&building={building}&room={room}"
    const val EDIT_ROOM = "edit-room?key={key}"
    const val RECHARGE = "recharge?campus={campus}&building={building}&room={room}"
    const val READINGS = "readings?key={key}"
    const val ORDER_DETAIL = "order?orderId={orderId}"
    const val ABOUT = "about"

    fun room(campus: String, building: String, room: String): String =
        "room?campus=${android.net.Uri.encode(campus)}" +
            "&building=${android.net.Uri.encode(building)}" +
            "&room=${android.net.Uri.encode(room)}"

    fun editRoom(key: String? = null): String =
        "edit-room?key=${android.net.Uri.encode(key.orEmpty())}"

    fun recharge(campus: String, building: String, room: String): String =
        "recharge?campus=${android.net.Uri.encode(campus)}" +
            "&building=${android.net.Uri.encode(building)}" +
            "&room=${android.net.Uri.encode(room)}"

    fun readings(key: String): String = "readings?key=${android.net.Uri.encode(key)}"

    fun orderDetail(orderId: String): String = "order?orderId=${android.net.Uri.encode(orderId)}"
}

private data class BottomDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val BOTTOM_DESTINATIONS =
    listOf(
        BottomDestination(
            route = Routes.DASHBOARD,
            label = "总览",
            icon = Icons.Outlined.Home,
            selectedIcon = Icons.Filled.Home,
        ),
        BottomDestination(
            route = Routes.ORDERS,
            label = "订单",
            icon = Icons.AutoMirrored.Outlined.List,
            selectedIcon = Icons.AutoMirrored.Filled.List,
        ),
        BottomDestination(
            route = Routes.CAMPUS_CARD,
            label = "校园卡",
            icon = AppIcons.CreditCardOutlined,
            selectedIcon = AppIcons.CreditCardFilled,
        ),
        BottomDestination(
            route = Routes.SETTINGS,
            label = "设置",
            icon = Icons.Outlined.Settings,
            selectedIcon = Icons.Filled.Settings,
        ),
    )

@Composable
fun WxxyshallRoot(activity: MainActivity) {
    val viewModel: AppViewModel = viewModel()
    val ready by viewModel.sessionReady.collectAsStateWithLifecycle()
    val loginRequired by viewModel.loginRequired.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val warmDeepLink by activity.warmDeepLink.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val promptShown by viewModel.notificationPromptShown.collectAsStateWithLifecycle()
    var explainNotifications by remember { mutableStateOf(false) }
    LaunchedEffect(session, promptShown) {
        if (
            session != null &&
                !promptShown &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
        ) {
            explainNotifications = true
        }
    }
    if (explainNotifications && session != null) {
        fun dismiss() {
            viewModel.markNotificationPromptShown()
            explainNotifications = false
        }
        AlertDialog(
            onDismissRequest = { dismiss() },
            title = { Text("开启余额提醒？") },
            text = { Text("通知用于低余额、每日余额和登录失效提醒。拒绝不影响查看历史，之后可在设置中开启。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        dismiss()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                ) {
                    Text("继续开启")
                }
            },
            dismissButton = { TextButton(onClick = { dismiss() }) { Text("暂不开启") } },
        )
    }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    if (!ready) {
        Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "正在恢复登录状态" }) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
        return
    }
    if (session == null && loginRequired) {
        LoginScreen(viewModel, snackbar)
        return
    }
    MainNavigation(
        activity = activity,
        viewModel = viewModel,
        snackbar = snackbar,
        warmDeepLink = warmDeepLink,
        onWarmDeepLinkConsumed = activity::consumeWarmDeepLink,
    )
}

@Composable
private fun MainNavigation(
    activity: FragmentActivity,
    viewModel: AppViewModel,
    snackbar: SnackbarHostState,
    warmDeepLink: android.net.Uri?,
    onWarmDeepLinkConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val mainPager = rememberPagerState(pageCount = { BOTTOM_DESTINATIONS.size })
    val scope = rememberCoroutineScope()
    val showBottomBar = route == Routes.HOME
    LaunchedEffect(route, mainPager.settledPage) {
        val screen =
            if (route == Routes.HOME) BOTTOM_DESTINATIONS[mainPager.settledPage].route else route
        screen?.let { com.micov.wxxyshall.diagnostics.Diagnostics.screen(it) }
    }
    fun selectMainTab(destination: BottomDestination) {
        val page = BOTTOM_DESTINATIONS.indexOf(destination)
        scope.launch { mainPager.animateScrollToPage(page) }
    }
    BackHandler(enabled = showBottomBar && mainPager.currentPage != 0) {
        scope.launch { mainPager.animateScrollToPage(0) }
    }
    val biometric = remember(activity) { BiometricAuth(activity) }
    val homeTargets by viewModel.targets.collectAsStateWithLifecycle()

    LaunchedEffect(warmDeepLink, homeTargets) {
        val uri = warmDeepLink ?: return@LaunchedEffect
        if (uri.scheme == "wxxyshall" && uri.host == "room") {
            val campus = uri.getQueryParameter("campus").orEmpty()
            val building = uri.getQueryParameter("building").orEmpty()
            val room = uri.getQueryParameter("room").orEmpty()
            val single = homeTargets.singleOrNull()
            if (
                single != null &&
                    single.campus == campus &&
                    single.building == building &&
                    single.room == room
            ) {
                mainPager.scrollToPage(0)
                navController.popBackStack(Routes.HOME, inclusive = false)
            } else if (campus.isNotBlank() && building.isNotBlank() && room.isNotBlank()) {
                navController.navigate(Routes.room(campus, building, room)) {
                    launchSingleTop = true
                }
            }
        }
        onWarmDeepLinkConsumed()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (wide && showBottomBar) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "电",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 17.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    BOTTOM_DESTINATIONS.forEach { destination ->
                        NavigationRailItem(
                            selected =
                                mainPager.currentPage == BOTTOM_DESTINATIONS.indexOf(destination),
                            onClick = { selectMainTab(destination) },
                            icon = {
                                Icon(
                                    if (
                                        mainPager.currentPage ==
                                            BOTTOM_DESTINATIONS.indexOf(destination)
                                    )
                                        destination.selectedIcon
                                    else destination.icon,
                                    null,
                                )
                            },
                            label = { Text(destination.label) },
                            colors =
                                NavigationRailItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor =
                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unselectedIconColor =
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor =
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    if (showBottomBar && !wide) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                        ) {
                            BOTTOM_DESTINATIONS.forEach { destination ->
                                val selected =
                                    mainPager.currentPage ==
                                        BOTTOM_DESTINATIONS.indexOf(destination)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (selected) return@NavigationBarItem
                                        selectMainTab(destination)
                                    },
                                    icon = {
                                        Icon(
                                            imageVector =
                                                if (selected) destination.selectedIcon
                                                else destination.icon,
                                            contentDescription = null,
                                        )
                                    },
                                    label = { Text(destination.label) },
                                    colors =
                                        NavigationBarItemDefaults.colors(
                                            indicatorColor =
                                                MaterialTheme.colorScheme.primaryContainer,
                                            selectedIconColor =
                                                MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor =
                                                MaterialTheme.colorScheme.onSurface,
                                            unselectedIconColor =
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor =
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = Modifier.padding(padding).widthIn(max = 1000.dp).fillMaxSize(),
                        enterTransition = { slideInHorizontally(tween(280)) { it } },
                        exitTransition = { slideOutHorizontally(tween(280)) { -it } },
                        popEnterTransition = { slideInHorizontally(tween(280)) { -it } },
                        popExitTransition = { slideOutHorizontally(tween(280)) { it } },
                    ) {
                        composable(Routes.HOME) {
                            MainTabPager(mainPager, Modifier.fillMaxSize()) { page ->
                                when (page) {
                                    0 -> {
                                        val singleDorm = homeTargets.singleOrNull()
                                        if (singleDorm != null) {
                                            com.micov.wxxyshall.ui.theme.DormThemeOverride(
                                                singleDorm.colorHex
                                            ) {
                                                RoomDetailScreen(
                                                    viewModel = viewModel,
                                                    target = singleDorm,
                                                    onBack = null,
                                                    onEdit = {
                                                        navController.navigate(
                                                            Routes.editRoom(singleDorm.key)
                                                        )
                                                    },
                                                    onRecharge = {
                                                        navController.navigate(
                                                            Routes.recharge(
                                                                singleDorm.campus,
                                                                singleDorm.building,
                                                                singleDorm.room,
                                                            )
                                                        )
                                                    },
                                                    onOpenTable = {
                                                        navController.navigate(
                                                            Routes.readings(singleDorm.key)
                                                        )
                                                    },
                                                    onAdd = {
                                                        navController.navigate(Routes.editRoom())
                                                    },
                                                )
                                            }
                                        } else {
                                            DashboardScreen(
                                                viewModel = viewModel,
                                                onRoom = { target ->
                                                    navController.navigate(
                                                        Routes.room(
                                                            target.campus,
                                                            target.building,
                                                            target.room,
                                                        )
                                                    )
                                                },
                                                onAdd = {
                                                    navController.navigate(Routes.editRoom())
                                                },
                                            )
                                        }
                                    }
                                    1 ->
                                        OrdersScreen(
                                            viewModel = viewModel,
                                            active =
                                                route == Routes.HOME && mainPager.settledPage == 1,
                                            onOrder = { order ->
                                                navController.navigate(
                                                    Routes.orderDetail(order.orderId)
                                                )
                                            },
                                        )
                                    2 ->
                                        CampusCardScreen(
                                            viewModel = viewModel,
                                            active =
                                                route == Routes.HOME && mainPager.settledPage == 2,
                                        )
                                    3 ->
                                        SettingsScreen(
                                            viewModel = viewModel,
                                            onAbout = { navController.navigate(Routes.ABOUT) },
                                            onOpenSection = { section ->
                                                navController.navigate(section.route)
                                            },
                                        )
                                }
                            }
                        }
                        composable(
                            route = Routes.ROOM,
                            arguments =
                                listOf(
                                    navArgument("campus") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                    navArgument("building") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                    navArgument("room") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                ),
                            deepLinks =
                                listOf(
                                    navDeepLink {
                                        uriPattern =
                                            "wxxyshall://room?campus={campus}&building={building}&room={room}"
                                    }
                                ),
                        ) { entry ->
                            val targets by viewModel.targets.collectAsStateWithLifecycle()
                            val campus = entry.arguments?.getString("campus").orEmpty()
                            val building = entry.arguments?.getString("building").orEmpty()
                            val room = entry.arguments?.getString("room").orEmpty()
                            val target =
                                remember(targets, campus, building, room) {
                                    targets.firstOrNull {
                                        it.campus == campus &&
                                            it.building == building &&
                                            it.room == room
                                    }
                                }
                            com.micov.wxxyshall.ui.theme.DormThemeOverride(target?.colorHex) {
                                RoomDetailScreen(
                                    viewModel = viewModel,
                                    target = target,
                                    onBack = { navController.popBackStack() },
                                    onEdit = {
                                        target?.let {
                                            navController.navigate(Routes.editRoom(it.key))
                                        }
                                    },
                                    onRecharge = {
                                        target?.let {
                                            navController.navigate(
                                                Routes.recharge(it.campus, it.building, it.room)
                                            )
                                        }
                                    },
                                    onOpenTable = {
                                        target?.let {
                                            navController.navigate(Routes.readings(it.key))
                                        }
                                    },
                                )
                            }
                        }
                        composable(
                            route = Routes.READINGS,
                            arguments =
                                listOf(
                                    navArgument("key") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    }
                                ),
                        ) { entry ->
                            val targets by viewModel.targets.collectAsStateWithLifecycle()
                            val key = entry.arguments?.getString("key").orEmpty()
                            val target =
                                remember(targets, key) { targets.firstOrNull { it.key == key } }
                            com.micov.wxxyshall.ui.theme.DormThemeOverride(target?.colorHex) {
                                ReadingTableScreen(
                                    viewModel = viewModel,
                                    target = target,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }
                        composable(
                            route = Routes.EDIT_ROOM,
                            arguments =
                                listOf(
                                    navArgument("key") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    }
                                ),
                        ) { entry ->
                            val targets by viewModel.targets.collectAsStateWithLifecycle()
                            val key = entry.arguments?.getString("key").orEmpty()
                            val existing =
                                remember(targets, key) { targets.firstOrNull { it.key == key } }
                            AddRoomScreen(
                                viewModel = viewModel,
                                existing = existing,
                                onBack = { navController.popBackStack() },
                                onSaved = { navController.popBackStack() },
                            )
                        }
                        composable(
                            route = Routes.RECHARGE,
                            arguments =
                                listOf(
                                    navArgument("campus") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                    navArgument("building") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                    navArgument("room") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                ),
                        ) { entry ->
                            val targets by viewModel.targets.collectAsStateWithLifecycle()
                            val campus = entry.arguments?.getString("campus").orEmpty()
                            val building = entry.arguments?.getString("building").orEmpty()
                            val room = entry.arguments?.getString("room").orEmpty()
                            val target =
                                remember(targets, campus, building, room) {
                                    targets.firstOrNull {
                                        it.campus == campus &&
                                            it.building == building &&
                                            it.room == room
                                    }
                                }
                            com.micov.wxxyshall.ui.theme.DormThemeOverride(target?.colorHex) {
                                RechargeScreen(
                                    viewModel = viewModel,
                                    target = target,
                                    biometric = biometric,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }
                        // Compatibility with tab destinations saved by older app versions.
                        listOf(
                                Routes.ORDERS to 1,
                                Routes.CAMPUS_CARD to 2,
                                Routes.SETTINGS to 3,
                            )
                            .forEach { (legacy, page) ->
                                composable(legacy) {
                                    LaunchedEffect(Unit) {
                                        mainPager.scrollToPage(page)
                                        navController.navigate(Routes.HOME) {
                                            popUpTo(Routes.HOME) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            }
                        composable(
                            route = Routes.ORDER_DETAIL,
                            arguments =
                                listOf(
                                    navArgument("orderId") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    }
                                ),
                        ) { entry ->
                            OrderDetailScreen(
                                viewModel = viewModel,
                                orderId = entry.arguments?.getString("orderId").orEmpty(),
                                onBack = { navController.popBackStack() },
                            )
                        }
                        com.micov.wxxyshall.ui.screens.SettingsSection.entries.forEach { section ->
                            composable(section.route) {
                                com.micov.wxxyshall.ui.screens.SettingsSectionScreen(
                                    section = section,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }
                        composable(Routes.ABOUT) {
                            AboutScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }
            }
        }
    }
}
