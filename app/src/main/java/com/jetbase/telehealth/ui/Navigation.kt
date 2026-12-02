package com.jetbase.telehealth.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.jetbase.telehealth.data.AuthState
import com.jetbase.telehealth.data.AuthenticatedAccount
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens

private val MAIN_ROUTES = setOf(
    "home", "care", "appointments", "health", "availability", "messages", "records", "vitals",
    "medications", "locator", "symptoms", "sos", "profile", "notifications", "edit-profile",
    "emergency-contacts", "settings", "dark-mode", "admin-dashboard", "admin-applications",
    "admin-verified-doctors", "admin-patients", "admin-profile", "admin-notifications", "admin-settings"
)

private val TOP_LEVEL_ROUTES = setOf("home", "care", "appointments", "health", "profile")

private val ROUTES_WITH_ID = listOf("chat/", "video/", "doctor/", "records/", "facility/", "appointment/", "appointment-confirmation/")
private val ROUTE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
private val CALL_ENDED_ROUTE_REGEX = Regex("^call-ended/[A-Za-z0-9_-]{1,128}/\\d{1,7}$")
private val SOS_CONFIRMATION_ROUTE_REGEX = Regex("^sos-confirmation/\\d{1,3}/(true|false)$")
private val RECORD_DETAIL_ROUTE_REGEX = Regex("^record/[A-Za-z0-9_-]{1,128}/[A-Za-z0-9_-]{1,128}$")
private val ADMIN_DETAIL_ROUTE_REGEX = Regex("^admin-application/[A-Za-z0-9_-]{1,128}$")

/** Only allow routes this app's NavHost actually defines, including notification payloads. */
fun isSupportedAppRoute(route: String): Boolean {
    if (route in MAIN_ROUTES) return true
    if (CALL_ENDED_ROUTE_REGEX.matches(route)) return true
    if (SOS_CONFIRMATION_ROUTE_REGEX.matches(route)) return true
    if (RECORD_DETAIL_ROUTE_REGEX.matches(route)) return true
    if (ADMIN_DETAIL_ROUTE_REGEX.matches(route)) return true
    return ROUTES_WITH_ID.any { prefix ->
        route.startsWith(prefix) && route.removePrefix(prefix).matches(ROUTE_ID_REGEX)
    }
}

fun authenticatedAccountDestination(account: AuthenticatedAccount): String = when (account) {
    is AuthenticatedAccount.Patient -> "main_graph"
    is AuthenticatedAccount.Doctor -> if (account.status == com.jetbase.telehealth.data.Config.VERIFICATION_APPROVED) "main_graph" else "doctor-verification"
    is AuthenticatedAccount.Admin -> "admin_graph"
}

private fun NavHostController.navigateToAccountRecovery(failure: Throwable, clearGate: Boolean = false) {
    navigate("account-recovery") {
        if (clearGate) popUpTo("gate") { inclusive = true }
        launchSingleTop = true
    }
    currentBackStackEntry?.savedStateHandle?.set(ACCOUNT_RECOVERY_MESSAGE, accountFailureMessage(failure))
    currentBackStackEntry?.savedStateHandle?.set(ACCOUNT_RECOVERY_CODE, accountFailureCode(failure))
}

@Composable
fun TeleHealthNavigation(repo: TeleHealthRepository, deepLinkRoute: String? = null) {
    val navController: NavHostController = rememberNavController()
    val authState by repo.authState().collectAsStateWithLifecycle(AuthState.Loading)

    LaunchedEffect(authState) {
        when (authState) {
            is AuthState.SignedIn -> if (navController.currentDestination?.route == "gate") {
                val account = repo.resolveAuthenticatedAccount()
                val destination = account.getOrNull()?.let(::authenticatedAccountDestination)
                if (destination == null) {
                    navController.navigateToAccountRecovery(account.exceptionOrNull()
                        ?: IllegalStateException("Account resolution failed."), clearGate = true)
                } else {
                    navController.navigate(destination) {
                        popUpTo("gate") { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            AuthState.SignedOut -> navController.navigate("auth_graph") {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
            AuthState.Loading -> Unit
        }
    }

    LaunchedEffect(deepLinkRoute, authState) {
        val route = deepLinkRoute ?: return@LaunchedEffect
        if (authState !is AuthState.SignedIn) return@LaunchedEffect
        val accountResult = repo.resolveAuthenticatedAccount()
        val account = accountResult.getOrNull()
        if (account == null) {
            navController.navigateToAccountRecovery(accountResult.exceptionOrNull()
                ?: IllegalStateException("Account resolution failed."))
            return@LaunchedEffect
        }
        val isAdmin = account is AuthenticatedAccount.Admin
        if (isAdmin && (route.startsWith("admin-") || route == "admin_graph")) {
            navController.navigate(route) { launchSingleTop = true }
        } else if (!isAdmin && (route.startsWith("admin-") || route == "admin_graph")) {
            navController.navigate("main_graph") { launchSingleTop = true }
        } else if (account is AuthenticatedAccount.Doctor && account.status != com.jetbase.telehealth.data.Config.VERIFICATION_APPROVED) {
            navController.navigate("doctor-verification") { launchSingleTop = true }
        } else if (isSupportedAppRoute(route)) {
            navController.navigate(route) { launchSingleTop = true }
        }
    }

    NavHost(
        navController = navController,
        startDestination = "gate",
        enterTransition = {
            if (targetState.destination.route in TOP_LEVEL_ROUTES &&
                initialState.destination.route in TOP_LEVEL_ROUTES
            ) {
                fadeIn(animationSpec = tween(180))
            } else {
                fadeIn(animationSpec = tween(220)) + slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(240)
                )
            }
        },
        exitTransition = {
            if (targetState.destination.route in TOP_LEVEL_ROUTES &&
                initialState.destination.route in TOP_LEVEL_ROUTES
            ) {
                fadeOut(animationSpec = tween(150))
            } else {
                fadeOut(animationSpec = tween(180))
            }
        },
        popEnterTransition = { fadeIn(animationSpec = tween(200)) },
        popExitTransition = {
            fadeOut(animationSpec = tween(200)) + slideOutOfContainer(
                AnimatedContentTransitionScope.SlideDirection.End,
                animationSpec = tween(240)
            )
        }
    ) {
        composable("gate") {
            SplashGateScreen()
        }

        navigation(startDestination = "welcome", route = "auth_graph") {
            composable("welcome") { WelcomeScreen(navController) }
            composable("verify") { AccountVerificationScreen(navController, repo) }
            composable(
                "onboarding/{page}",
                arguments = listOf(navArgument("page") { type = NavType.IntType })
            ) { entry -> OnboardingScreen(navController, entry.arguments?.getInt("page") ?: 1) }
            composable("login") { LoginScreen(navController, repo) }
            composable("register") { RegisterScreen(navController, repo) }
            composable("forgot") { ForgotPasswordScreen(navController, repo) }
        }

        navigation(startDestination = "home", route = "main_graph") {
            composable("home") { HomeScreen(navController, repo) }
            composable("care") { DoctorDiscoveryScreen(navController, repo) }
            composable("appointments") { AppointmentsScreen(navController, repo) }
            composable("health") { HealthScreen(navController, repo) }
            composable("profile") { ProfileScreen(navController, repo) }

            composable("availability") { AvailabilityScreen(navController, repo) }
            composable("messages") { ChatListScreen(navController, repo) }
            composable("records") { RecordsScreen(navController, repo) }
            composable("vitals") { VitalsScreen(navController, repo) }
            composable("medications") { RemindersScreen(navController, repo) }
            composable("locator") { LocatorScreen(navController, repo) }
            composable("symptoms") { SymptomCheckerScreen(navController) }
            composable("sos") { SosScreen(navController, repo) }
            composable("notifications") { NotificationsScreen(navController, repo) }
            composable("edit-profile") { EditProfileScreen(navController, repo) }
            composable("emergency-contacts") { EmergencyContactsScreen(navController, repo) }
            composable("settings") { SettingsScreen(navController, repo) }
            composable("dark-mode") { DarkModeScreen(navController) }
            composable("appointment/{appointmentId}", arguments = listOf(
                navArgument("appointmentId") { type = NavType.StringType }
            )) { entry ->
                AppointmentFlowScreen(navController, repo, entry.arguments?.getString("appointmentId").orEmpty(), confirmation = false)
            }
            composable("appointment-confirmation/{appointmentId}", arguments = listOf(
                navArgument("appointmentId") { type = NavType.StringType }
            )) { entry ->
                AppointmentFlowScreen(navController, repo, entry.arguments?.getString("appointmentId").orEmpty(), confirmation = true)
            }
            composable("call-ended/{appointmentId}/{durationSeconds}", arguments = listOf(
                navArgument("appointmentId") { type = NavType.StringType },
                navArgument("durationSeconds") { type = NavType.IntType }
            )) { entry ->
                CallEndedScreen(
                    navController,
                    repo,
                    entry.arguments?.getString("appointmentId").orEmpty(),
                    entry.arguments?.getInt("durationSeconds") ?: 0
                )
            }
            composable("facility/{clinicId}", arguments = listOf(
                navArgument("clinicId") { type = NavType.StringType }
            )) { entry ->
                FacilityDetailsScreen(navController, repo, entry.arguments?.getString("clinicId").orEmpty())
            }
            composable("sos-confirmation/{contactsNotified}/{smsSent}", arguments = listOf(
                navArgument("contactsNotified") { type = NavType.IntType },
                navArgument("smsSent") { type = NavType.BoolType }
            )) { entry ->
                EmergencyAlertConfirmationScreen(
                    navController,
                    entry.arguments?.getInt("contactsNotified") ?: 0,
                    entry.arguments?.getBoolean("smsSent") ?: false
                )
            }
            composable("record/{patientId}/{recordId}", arguments = listOf(
                navArgument("patientId") { type = NavType.StringType },
                navArgument("recordId") { type = NavType.StringType }
            )) { entry ->
                MedicalRecordDetailsScreen(
                    navController,
                    repo,
                    entry.arguments?.getString("patientId").orEmpty(),
                    entry.arguments?.getString("recordId").orEmpty()
                )
            }

            composable(
                "doctor/{doctorId}",
                arguments = listOf(navArgument("doctorId") { type = NavType.StringType })
            ) { backStackEntry ->
                DoctorDetailScreen(navController, repo, backStackEntry.arguments?.getString("doctorId").orEmpty())
            }
            composable(
                "video/{appointmentId}",
                arguments = listOf(navArgument("appointmentId") { type = NavType.StringType })
            ) { backStackEntry ->
                VideoCallScreen(navController, repo, backStackEntry.arguments?.getString("appointmentId").orEmpty())
            }
            composable(
                "chat/{conversationId}",
                arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
            ) { backStackEntry ->
                ChatScreen(navController, repo, backStackEntry.arguments?.getString("conversationId").orEmpty())
            }
            composable(
                "records/{patientId}",
                arguments = listOf(navArgument("patientId") { type = NavType.StringType })
            ) { backStackEntry ->
                RecordsScreen(navController, repo, backStackEntry.arguments?.getString("patientId"))
            }
        }

        composable("doctor-verification") { DoctorVerificationStatusScreen(navController, repo) }
        composable("account-recovery") { AccountRecoveryScreen(navController, repo) }

        navigation(startDestination = "admin-dashboard", route = "admin_graph") {
            composable("admin-dashboard") { AdminDashboardScreen(navController, repo) }
            composable("admin-applications") { AdminApplicationsScreen(navController, repo) }
            composable("admin-verified-doctors") { AdminApplicationsScreen(navController, repo, com.jetbase.telehealth.data.Config.VERIFICATION_APPROVED) }
            composable("admin-patients") { AdminPatientsScreen(navController, repo) }
            composable("admin-profile") { AdminProfileScreen(navController, repo) }
            composable("admin-notifications") { AdminNotificationsScreen(navController, repo) }
            composable("admin-settings") { AdminSettingsScreen(navController, repo) }
            composable("admin-application/{doctorUid}", arguments = listOf(navArgument("doctorUid") { type = NavType.StringType })) { entry ->
                AdminApplicationDetailScreen(navController, repo, entry.arguments?.getString("doctorUid").orEmpty())
            }
        }
    }
}

@Composable
private fun SplashGateScreen() {
    val tokens = TeleHealthThemeTokens.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.primarySoft,
                modifier = Modifier.size(76.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.HealthAndSafety,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Text(
                text = "TeleHealth",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.6.dp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
