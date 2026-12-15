package com.example.personal_management_app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import com.example.personal_management_app.core.notifications.AppFirebaseMessagingService
import com.example.personal_management_app.ui.navigation.NotificationDeepLink
import com.example.personal_management_app.ui.navigation.PersonalManagementApp
import com.example.personal_management_app.ui.theme.PersonalManagementAppTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var pendingDeepLink by mutableStateOf<NotificationDeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            PersonalManagementApp(
                pendingDeepLink = pendingDeepLink,
                onDeepLinkConsumed = { pendingDeepLink = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val type = intent?.getStringExtra(AppFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE) ?: return
        pendingDeepLink = NotificationDeepLink(
            notificationId = intent.getStringExtra(AppFirebaseMessagingService.EXTRA_NOTIFICATION_ID),
            type = type,
            referenceType = intent.getStringExtra(AppFirebaseMessagingService.EXTRA_REFERENCE_TYPE),
            referenceId = intent.getStringExtra(AppFirebaseMessagingService.EXTRA_REFERENCE_ID)
        )
        intent.removeExtra(AppFirebaseMessagingService.EXTRA_NOTIFICATION_TYPE)
    }
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    PersonalManagementAppTheme {
        PersonalManagementApp()
    }
}
