package com.example.personal_management_app.ui.navigation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.personal_management_app.ui.screen.HomeScreen
import com.example.personal_management_app.ui.screen.archive.ArchiveScreen
import com.example.personal_management_app.ui.screen.auth.ForgotPasswordScreen
import com.example.personal_management_app.ui.screen.auth.LoginScreen
import com.example.personal_management_app.ui.screen.auth.RegisterScreen
import com.example.personal_management_app.ui.screen.help.HelpScreen
import com.example.personal_management_app.ui.screen.note_screen.NoteEditScreen
import com.example.personal_management_app.ui.screen.note_screen.NoteScreen
import com.example.personal_management_app.ui.screen.notifications.NotificationScreen
import com.example.personal_management_app.ui.screen.profile.ProfileScreen
import com.example.personal_management_app.ui.screen.reminder.ReminderScreen
import com.example.personal_management_app.ui.screen.settings.SettingsScreen
import com.example.personal_management_app.ui.screen.tag.TagScreen
import com.example.personal_management_app.ui.screen.trash.TrashScreen
import com.example.personal_management_app.viewmodel.AuthViewModel

private val PUBLIC_AUTH_ROUTES = setOf(
    "login_screen",
    "register_screen",
    "forgot_password_screen"
)

private const val NOTIF_PERMISSION_PREFS = "notification_permission_prefs"
private const val KEY_PERMISSION_REQUESTED = "post_notifications_requested"

data class NotificationDeepLink(
    val notificationId: String?,
    val type: String,
    val referenceType: String?,
    val referenceId: String?
)

@Composable
fun PersonalManagementApp(
    pendingDeepLink: NotificationDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    authViewModel: AuthViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val startDestination = remember {
        if (authViewModel.hasValidSession()) "home_screen" else "login_screen"
    }
    val session by authViewModel.getSession().collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Granted or denied — in-app Notification Center works either way */ }

    LaunchedEffect(session) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (session == null && currentRoute != null && currentRoute !in PUBLIC_AUTH_ROUTES) {
            navController.navigate("login_screen") {
                popUpTo(0) { inclusive = true }
            }
        } else if (session != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val prefs = context.getSharedPreferences(NOTIF_PERMISSION_PREFS, Context.MODE_PRIVATE)
            val alreadyRequested = prefs.getBoolean(KEY_PERMISSION_REQUESTED, false)
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !alreadyRequested) {
                prefs.edit().putBoolean(KEY_PERMISSION_REQUESTED, true).apply()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(session, pendingDeepLink) {
        val deepLink = pendingDeepLink ?: return@LaunchedEffect
        if (session == null) return@LaunchedEffect

        val targetRoute = when {
            deepLink.type == "COLLAB_INVITE_RECEIVED" -> "notifications_screen"
            deepLink.type in setOf("COLLAB_INVITE_ACCEPTED", "COLLAB_ROLE_CHANGED") &&
                !deepLink.referenceId.isNullOrBlank() -> "notes/${deepLink.referenceId}/edit"
            deepLink.type == "FEEDBACK_STATUS_UPDATED" -> "help_screen"
            else -> "notifications_screen"
        }

        navController.navigate(targetRoute) {
            launchSingleTop = true
        }
        onDeepLinkConsumed()
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable("login_screen") {
            LoginScreen(navController = navController)
        }
        composable("home_screen") {
            HomeScreen(navController = navController)
        }
        composable("register_screen") {
            RegisterScreen(navController = navController)
        }
        composable("note_screen") {
            NoteScreen(navController = navController)
        }
        composable("reminder_screen") {
            ReminderScreen(navController = navController)
        }
        composable("archive_screen") {
            ArchiveScreen(navController = navController)
        }
        composable("profile_screen") {
            ProfileScreen(navController = navController)
        }
        composable("forgot_password_screen") {
            ForgotPasswordScreen(navController = navController)
        }
        composable(
            route = "notes/{noteId}/edit?panelId={panelId}",
            arguments = listOf(
                navArgument("panelId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            NoteEditScreen(navController = navController)
        }
        composable("notes/add") {
            NoteEditScreen(navController = navController)
        }
        composable("trash_screen") {
            TrashScreen(navController = navController)
        }
        composable("labels_screen") {
            TagScreen(navController = navController)
        }
        composable("settings_screen") {
            SettingsScreen(navController = navController)
        }
        composable("help_screen") {
            HelpScreen(navController = navController)
        }
        composable("notifications_screen") {
            NotificationScreen(navController = navController)
        }
    }
}
