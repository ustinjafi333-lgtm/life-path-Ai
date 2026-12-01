package com.example.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.remote.AuthSession
import com.example.di.AppContainer
import com.example.presentation.LifePathViewModel
import com.example.presentation.auth.ForgotPasswordScreen
import com.example.presentation.auth.LoginScreen
import com.example.presentation.auth.SignUpScreen
import com.example.presentation.auth.WelcomeScreen
import com.example.presentation.coach.AICoachScreen
import com.example.presentation.focus.FocusScreen
import com.example.presentation.goals.CreateGoalScreen
import com.example.presentation.goals.GoalBreakdownReviewScreen
import com.example.presentation.goals.GoalDetailScreen
import com.example.presentation.goals.GoalsScreen
import com.example.presentation.home.HomeScreen
import com.example.presentation.maps.FocusSpotsMapScreen
import com.example.presentation.onboarding.OnboardingChatScreen
import com.example.presentation.outdoor.ActivityTrackingScreen
import com.example.presentation.outdoor.ExtracurricularScreen
import com.example.presentation.outdoor.OutdoorDashboardScreen
import com.example.presentation.outdoor.OutdoorHistoryScreen
import com.example.presentation.planner.PlannerScreen
import com.example.presentation.planner.TaskDetailScreen
import com.example.presentation.profile.ProfileScreen
import com.example.presentation.reports.ReportDetailScreen
import com.example.presentation.reports.ReportsScreen
import com.example.presentation.settings.SettingsScreen
import com.example.presentation.splash.SplashScreen
import com.example.presentation.wellness.WellnessScreen
import com.example.utils.NetworkMonitor
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import java.time.LocalDate

object Routes {
    // Auth Graph
    const val SPLASH = "splash"
    const val WELCOME = "welcome"
    const val LOGIN = "login"
    const val SIGN_UP = "sign_up"
    const val FORGOT_PASSWORD = "forgot_password"

    // Main Bottom Bar Tabs
    const val HOME = "home"
    const val GOALS = "goals"
    const val PLANNER = "planner"
    const val COACH = "coach"
    const val REPORTS = "reports"

    // Secondary Authenticated Routes
    const val ONBOARDING = "onboarding"
    const val GOAL_DETAIL = "goal_detail/{goalId}"
    const val CREATE_GOAL = "create_goal?editGoalId={editGoalId}"
    const val BREAKDOWN_REVIEW = "breakdown_review"
    const val TASK_DETAIL = "task_detail?taskId={taskId}&epochDay={epochDay}"
    const val REPORT_DETAIL = "report_detail/{reportId}"
    const val PROFILE = "profile"
    const val WELLNESS = "wellness"
    const val FOCUS = "focus"
    const val FOCUS_SPOTS_MAP = "focus_spots_map"
    const val OUTDOOR_DASHBOARD = "outdoor_dashboard"
    const val ACTIVITY_TRACKING = "activity_tracking"
    const val OUTDOOR_HISTORY = "outdoor_history"
    const val EXTRACURRICULAR = "extracurricular"
    const val SETTINGS = "settings"

    fun goalDetail(goalId: String) = "goal_detail/$goalId"
    fun createGoal(editGoalId: String? = null) =
        if (editGoalId != null) "create_goal?editGoalId=$editGoalId" else "create_goal"
    fun taskDetail(taskId: String? = null, epochDay: Long = LocalDate.now().toEpochDay()) =
        if (taskId != null) "task_detail?taskId=$taskId&epochDay=$epochDay" else "task_detail?epochDay=$epochDay"
    fun reportDetail(reportId: String) = "report_detail/$reportId"
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

private val mainTabs = listOf(
    BottomNavTab(Routes.HOME, "Home", Icons.Rounded.Home, "nav_home"),
    BottomNavTab(Routes.GOALS, "Goals", Icons.Rounded.Flag, "nav_goals"),
    BottomNavTab(Routes.PLANNER, "Planner", Icons.Rounded.CalendarMonth, "nav_planner"),
    BottomNavTab(Routes.COACH, "Coach", Icons.Rounded.AutoAwesome, "nav_coach"),
    BottomNavTab(Routes.REPORTS, "Reports", Icons.Rounded.Assessment, "nav_reports")
)

@Composable
fun LifePathRootApp() {
    val context = LocalContext.current
    val preferences = remember { AppContainer.getInstance(context).preferences }
    val firebaseAuth = remember { runCatching { Firebase.auth }.getOrNull() }
    var firebaseUser by remember { mutableStateOf<FirebaseUser?>(firebaseAuth?.currentUser) }
    val savedGuestId by preferences.guestUserId.collectAsStateWithLifecycle(initialValue = null)

    DisposableEffect(firebaseAuth) {
        val auth = firebaseAuth ?: return@DisposableEffect onDispose {}
        val listener = FirebaseAuth.AuthStateListener { state ->
            firebaseUser = state.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val activeSession: AuthSession? = when {
        firebaseUser != null -> AuthSession(
            uid = firebaseUser!!.uid,
            displayName = firebaseUser!!.displayName?.ifBlank { "LifePath Member" } ?: "LifePath Member",
            email = firebaseUser!!.email ?: ""
        )
        !savedGuestId.isNullOrBlank() -> AuthSession(
            uid = savedGuestId!!,
            displayName = "Guest Member",
            email = "guest@lifepath.ai",
            isGuest = true
        )
        else -> null
    }

    if (activeSession == null) {
        AuthNavFlow(
            onAuthResolved = {
                firebaseUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(activeSession.uid) {
            AuthenticatedLifePathApp(session = activeSession)
        }
    }
}

@Composable
private fun AuthNavFlow(
    onAuthResolved: () -> Unit
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = Routes.SPLASH
    ) {
        composable(Routes.SPLASH) {
            SplashScreen(
                onAuthenticated = onAuthResolved,
                onUnauthenticated = {
                    navController.navigate(Routes.WELCOME) {
                        popUpTo(Routes.SPLASH) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.WELCOME) {
            WelcomeScreen(
                onNavigateToLogin = { navController.navigate(Routes.LOGIN) },
                onNavigateToSignUp = { navController.navigate(Routes.SIGN_UP) },
                onAuthSuccess = onAuthResolved
            )
        }
        composable(Routes.LOGIN) {
            LoginScreen(
                onBack = { navController.popBackStack() },
                onNavigateToSignUp = {
                    navController.navigate(Routes.SIGN_UP) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
                onNavigateToForgotPassword = { navController.navigate(Routes.FORGOT_PASSWORD) },
                onAuthSuccess = onAuthResolved
            )
        }
        composable(Routes.SIGN_UP) {
            SignUpScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLogin = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(Routes.SIGN_UP) { inclusive = true }
                    }
                },
                onAuthSuccess = onAuthResolved
            )
        }
        composable(Routes.FORGOT_PASSWORD) {
            ForgotPasswordScreen(onBack = { navController.popBackStack() })
        }
    }
}

@Composable
private fun AuthenticatedLifePathApp(session: AuthSession) {
    val context = LocalContext.current
    val viewModel: LifePathViewModel = viewModel(
        key = session.uid,
        factory = LifePathViewModel.provideFactory(
            context = context,
            userId = session.uid,
            displayName = session.displayName,
            email = session.email
        )
    )

    val profileReady by viewModel.profileReady.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isOnline by remember(context) { NetworkMonitor.observeIsOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var checkedInitialOnboarding by remember(session.uid) { mutableStateOf(false) }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(profileReady, profile?.onboardingCompleted) {
        if (profileReady && !checkedInitialOnboarding) {
            checkedInitialOnboarding = true
            if (profile != null && profile?.onboardingCompleted == false) {
                navController.navigate(Routes.ONBOARDING) {
                    launchSingleTop = true
                }
            }
        }
    }

    if (!profileReady) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(
        Routes.HOME, Routes.GOALS, Routes.PLANNER, Routes.COACH, Routes.REPORTS
    )

    fun switchMainTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(windowInsets = WindowInsets.navigationBars) {
                    mainTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { switchMainTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag(tab.tag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onNavigateToCreateGoal = { navController.navigate(Routes.createGoal()) },
                    onNavigateToGoalDetail = { id -> navController.navigate(Routes.goalDetail(id)) },
                    onNavigateToTaskDetail = { id -> navController.navigate(Routes.taskDetail(taskId = id)) },
                    onNavigateToPlanner = { switchMainTab(Routes.PLANNER) },
                    onNavigateToGoals = { switchMainTab(Routes.GOALS) },
                    onNavigateToCoach = { switchMainTab(Routes.COACH) },
                    onNavigateToWellness = { navController.navigate(Routes.WELLNESS) },
                    onNavigateToFocus = { navController.navigate(Routes.FOCUS) },
                    onNavigateToFocusMap = { navController.navigate(Routes.FOCUS_SPOTS_MAP) },
                    onNavigateToOutdoor = { navController.navigate(Routes.OUTDOOR_DASHBOARD) },
                    onNavigateToExtracurricular = { navController.navigate(Routes.EXTRACURRICULAR) },
                    onNavigateToProfile = { navController.navigate(Routes.PROFILE) },
                    onNavigateToSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }

            composable(Routes.GOALS) {
                GoalsScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onCreateGoal = { navController.navigate(Routes.createGoal()) },
                    onGoalClick = { id -> navController.navigate(Routes.goalDetail(id)) }
                )
            }

            composable(Routes.PLANNER) {
                PlannerScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onCreateTask = { epoch -> navController.navigate(Routes.taskDetail(epochDay = epoch)) },
                    onTaskClick = { id -> navController.navigate(Routes.taskDetail(taskId = id)) },
                    onOpenOutdoor = { navController.navigate(Routes.OUTDOOR_DASHBOARD) },
                    onOpenExtracurricular = { navController.navigate(Routes.EXTRACURRICULAR) }
                )
            }

            composable(Routes.COACH) {
                AICoachScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }

            composable(Routes.REPORTS) {
                ReportsScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onReportClick = { id -> navController.navigate(Routes.reportDetail(id)) },
                    onOpenOutdoorDashboard = { navController.navigate(Routes.OUTDOOR_DASHBOARD) },
                    onOpenOutdoorHistory = { navController.navigate(Routes.OUTDOOR_HISTORY) }
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingChatScreen(
                    viewModel = viewModel,
                    onFinishedToHome = {
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    },
                    onFinishedToRoadmapReview = {
                        navController.navigate(Routes.BREAKDOWN_REVIEW) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    }
                )
            }

            composable(
                route = Routes.GOAL_DETAIL,
                arguments = listOf(navArgument("goalId") { type = NavType.StringType })
            ) { backStack ->
                val goalId = backStack.arguments?.getString("goalId") ?: return@composable
                GoalDetailScreen(
                    goalId = goalId,
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onBack = { navController.popBackStack() },
                    onEditGoal = { id -> navController.navigate(Routes.createGoal(id)) },
                    onOpenBreakdownReview = { navController.navigate(Routes.BREAKDOWN_REVIEW) },
                    onTaskClick = { id -> navController.navigate(Routes.taskDetail(taskId = id)) },
                    onOpenOutdoor = { navController.navigate(Routes.OUTDOOR_DASHBOARD) }
                )
            }

            composable(
                route = Routes.CREATE_GOAL,
                arguments = listOf(
                    navArgument("editGoalId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStack ->
                val editId = backStack.arguments?.getString("editGoalId")
                CreateGoalScreen(
                    editGoalId = editId,
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onBack = { navController.popBackStack() },
                    onSavedGoal = { savedId ->
                        navController.navigate(Routes.goalDetail(savedId)) {
                            popUpTo(Routes.CREATE_GOAL) { inclusive = true }
                        }
                    },
                    onOpenBreakdownReview = {
                        navController.navigate(Routes.BREAKDOWN_REVIEW)
                    }
                )
            }

            composable(Routes.BREAKDOWN_REVIEW) {
                GoalBreakdownReviewScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onApproved = { savedId ->
                        navController.navigate(Routes.goalDetail(savedId)) {
                            popUpTo(Routes.HOME) { inclusive = false }
                        }
                    }
                )
            }

            composable(
                route = Routes.TASK_DETAIL,
                arguments = listOf(
                    navArgument("taskId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("epochDay") {
                        type = NavType.LongType
                        defaultValue = LocalDate.now().toEpochDay()
                    }
                )
            ) { backStack ->
                val taskId = backStack.arguments?.getString("taskId")
                val epochDay = backStack.arguments?.getLong("epochDay") ?: LocalDate.now().toEpochDay()
                TaskDetailScreen(
                    taskId = taskId,
                    defaultEpochDay = epochDay,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.REPORT_DETAIL,
                arguments = listOf(navArgument("reportId") { type = NavType.StringType })
            ) { backStack ->
                val reportId = backStack.arguments?.getString("reportId") ?: return@composable
                ReportDetailScreen(
                    reportId = reportId,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onRerunOnboarding = { navController.navigate(Routes.ONBOARDING) }
                )
            }

            composable(Routes.WELLNESS) {
                WellnessScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.FOCUS) {
                FocusScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenFocusMap = { navController.navigate(Routes.FOCUS_SPOTS_MAP) }
                )
            }

            composable(Routes.FOCUS_SPOTS_MAP) {
                FocusSpotsMapScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.OUTDOOR_DASHBOARD) {
                OutdoorDashboardScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onBack = { navController.popBackStack() },
                    onOpenLiveTracker = { navController.navigate(Routes.ACTIVITY_TRACKING) },
                    onOpenHistory = { navController.navigate(Routes.OUTDOOR_HISTORY) },
                    onOpenExtracurricular = { navController.navigate(Routes.EXTRACURRICULAR) }
                )
            }

            composable(Routes.ACTIVITY_TRACKING) {
                ActivityTrackingScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.OUTDOOR_HISTORY) {
                OutdoorHistoryScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.EXTRACURRICULAR) {
                ExtracurricularScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    isOnline = isOnline,
                    onBack = { navController.popBackStack() },
                    onOpenProfile = { navController.navigate(Routes.PROFILE) },
                    onSignedOut = {
                        // AuthStateListener automatically switches back to AuthNavFlow
                    }
                )
            }
        }
    }
}
