package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jetbase.telehealth.data.AuthState
import com.jetbase.telehealth.data.TeleHealthRepository

private val MAIN_ROUTES = setOf(
    "home", "care", "appointments", "availability", "messages", "records", "vitals",
    "medications", "locator", "symptoms", "sos", "profile", "notifications"
)

private val ROUTES_WITH_ID = listOf("chat/", "video/", "doctor/", "records/")
private val ROUTE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")

/** Only allow routes this app's NavHost actually defines, including notification payloads. */
fun isSupportedAppRoute(route: String): Boolean {
    if (route in MAIN_ROUTES) return true
    return ROUTES_WITH_ID.any { prefix ->
        route.startsWith(prefix) && route.removePrefix(prefix).matches(ROUTE_ID_REGEX)
    }
}

@Composable
fun TeleHealthNavigation(repo: TeleHealthRepository, deepLinkRoute: String? = null) {
    val navController: NavHostController = rememberNavController()
    val authState by repo.authState().collectAsStateWithLifecycle(AuthState.Loading)

    LaunchedEffect(authState) {
        when (authState) {
            is AuthState.SignedIn -> navController.navigate("home") {
                popUpTo("gate") { inclusive = true }
                launchSingleTop = true
            }
            AuthState.SignedOut -> navController.navigate("login") {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
            AuthState.Loading -> Unit
        }
    }

    LaunchedEffect(deepLinkRoute, authState) {
        val route = deepLinkRoute ?: return@LaunchedEffect
        if (authState !is AuthState.SignedIn) return@LaunchedEffect
        if (isSupportedAppRoute(route)) {
            navController.navigate(route) { launchSingleTop = true }
        }
    }

    NavHost(navController = navController, startDestination = "gate") {
        composable("gate") {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        composable("login") { LoginScreen(navController, repo) }
        composable("register") { RegisterScreen(navController, repo) }
        composable("forgot") { ForgotPasswordScreen(navController, repo) }

        composable("home") { HomeScreen(navController, repo) }
        composable("care") { DoctorDiscoveryScreen(navController, repo) }
        composable("appointments") { AppointmentsScreen(navController, repo) }
        composable("availability") { AvailabilityScreen(navController, repo) }
        composable("messages") { ChatListScreen(navController, repo) }
        composable("records") { RecordsScreen(navController, repo) }
        composable("vitals") { VitalsScreen(navController, repo) }
        composable("medications") { RemindersScreen(navController, repo) }
        composable("locator") { LocatorScreen(navController, repo) }
        composable("symptoms") { SymptomCheckerScreen(navController) }
        composable("sos") { SosScreen(navController, repo) }
        composable("profile") { ProfileScreen(navController, repo) }
        composable("notifications") { NotificationsScreen(navController, repo) }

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
}
