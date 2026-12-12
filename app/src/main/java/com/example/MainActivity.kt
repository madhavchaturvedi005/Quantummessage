package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.notifications.NotificationHelper
import com.example.security.DeviceLockAuth
import androidx.activity.compose.BackHandler
import com.example.ui.screens.ChatThreadScreen
import com.example.ui.screens.GroupInfoScreen
import com.example.ui.screens.NewGroupScreen
import com.example.ui.viewmodel.Overlay
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingFlowScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.QuantumMeshTheme
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.MessengerViewModel
import com.example.ui.viewmodel.OnboardingStep

// FragmentActivity required for BiometricPrompt (phone PIN / pattern / password).
class MainActivity : FragmentActivity() {

    private val viewModel: MessengerViewModel by viewModels()

    /**
     * System permission / credential dialogs stop this activity without the user
     * leaving the app. Skip re-locking so those dialogs don't crash or soft-lock UX.
     */
    @Volatile
    var suppressLockOnStop: Boolean = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        suppressLockOnStop = false
        if (granted) {
            viewModel.grantPermission("NOTIFICATIONS")
        }
    }

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        suppressLockOnStop = false
        val bluetoothOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            result[Manifest.permission.BLUETOOTH_SCAN] == true &&
                result[Manifest.permission.BLUETOOTH_CONNECT] == true &&
                result[Manifest.permission.BLUETOOTH_ADVERTISE] == true
        } else {
            true
        }
        val locationOk = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (bluetoothOk) viewModel.grantPermission("BLUETOOTH")
        if (locationOk) viewModel.grantPermission("LOCATION")
        // Mesh stays OFF unless the user enables it in Settings (experimental).
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannels(this)
        syncGrantedPermissions()
        handleNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            QuantumMeshTheme {
              Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                val isBootstrapping by viewModel.isBootstrapping.collectAsState()
                val onboardingStep by viewModel.onboardingStep.collectAsState()
                val activeConversationId by viewModel.activeConversationId.collectAsState()
                val deviceLockEnabled by viewModel.deviceLockEnabled.collectAsState()
                val deviceUnlocked by viewModel.deviceUnlocked.collectAsState()
                val lockMessage by viewModel.deviceLockMessage.collectAsState()
                val overlay by viewModel.overlay.collectAsState()

                when {
                    isBootstrapping -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                    deviceLockEnabled && !deviceUnlocked &&
                        onboardingStep == OnboardingStep.COMPLETED -> {
                        DeviceLockGate(
                            message = lockMessage,
                            onUnlock = {
                                suppressLockOnStop = true
                                DeviceLockAuth.authenticate(
                                    activity = this@MainActivity,
                                    title = "Unlock QuantumMesh",
                                    subtitle = "Use your phone PIN, pattern, or password",
                                    onSuccess = {
                                        suppressLockOnStop = false
                                        viewModel.markDeviceUnlocked()
                                    },
                                    onError = {
                                        suppressLockOnStop = false
                                        viewModel.setDeviceLockMessage(it)
                                    },
                                    onCanceled = { suppressLockOnStop = false }
                                )
                            }
                        )
                    }
                    onboardingStep != OnboardingStep.COMPLETED -> {
                        OnboardingFlowScreen(
                            viewModel = viewModel,
                            onComplete = {
                                viewModel.setOnboardingStep(OnboardingStep.COMPLETED)
                            },
                            onRequestNotificationPermission = {
                                maybeRequestNotificationPermission(force = true)
                            },
                            onRequestBluetoothPermission = {
                                maybeRequestBlePermissions(force = true, includeLocation = false)
                            },
                            onRequestLocationPermission = {
                                maybeRequestLocationPermission(force = true)
                            }
                        )
                    }
                    overlay == Overlay.NEW_GROUP -> NewGroupScreen(viewModel = viewModel)
                    activeConversationId != null && overlay == Overlay.GROUP_INFO ->
                        GroupInfoScreen(viewModel = viewModel)
                    activeConversationId != null -> {
                        BackHandler { viewModel.closeChat() }
                        ChatThreadScreen(
                            viewModel = viewModel,
                            onBack = { viewModel.closeChat() }
                        )
                    }
                    else -> MainAppScaffold(viewModel = viewModel)
                }
              }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !suppressLockOnStop) {
            viewModel.lockSessionIfNeeded()
        }
    }

    override fun onResume() {
        super.onResume()
        // Permission / biometric dialogs set this; clear once we're interactive again.
        suppressLockOnStop = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val conversationId = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
        if (!conversationId.isNullOrBlank()) {
            intent.removeExtra(NotificationHelper.EXTRA_CONVERSATION_ID)
            viewModel.openConversationById(conversationId)
        }
    }

    private fun syncGrantedPermissions() {
        maybeRequestNotificationPermission(force = false)
        maybeRequestBlePermissions(force = false, includeLocation = true)
    }

    private fun maybeRequestNotificationPermission(force: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            viewModel.grantPermission("NOTIFICATIONS")
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.grantPermission("NOTIFICATIONS")
        } else if (force) {
            runCatching {
                suppressLockOnStop = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.onFailure {
                suppressLockOnStop = false
                viewModel.grantPermission("NOTIFICATIONS")
            }
        }
    }

    private fun maybeRequestLocationPermission(force: Boolean = false) {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.grantPermission("LOCATION")
        } else if (force) {
            runCatching {
                suppressLockOnStop = true
                blePermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
            }.onFailure {
                suppressLockOnStop = false
                viewModel.grantPermission("LOCATION")
            }
        }
    }

    private fun maybeRequestBlePermissions(
        force: Boolean = false,
        includeLocation: Boolean = true
    ) {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            ).forEach { perm ->
                if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                    needed += perm
                }
            }
        } else {
            // Pre-Android 12 BLE uses location; treat BT as available once location is granted.
            if (!includeLocation) {
                viewModel.grantPermission("BLUETOOTH")
            }
        }
        if (includeLocation &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (needed.isEmpty()) {
            viewModel.grantPermission("BLUETOOTH")
            if (includeLocation ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                viewModel.grantPermission("LOCATION")
            }
        } else if (force) {
            runCatching {
                suppressLockOnStop = true
                blePermissionLauncher.launch(needed.toTypedArray())
            }.onFailure {
                suppressLockOnStop = false
                viewModel.grantPermission("BLUETOOTH")
                if (includeLocation) viewModel.grantPermission("LOCATION")
            }
        }
    }
}

@Composable
private fun DeviceLockGate(
    message: String?,
    onUnlock: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp)
            .testTag("device_lock_gate"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "QuantumMesh is locked",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Unlock with the PIN, pattern, or password set on this phone.",
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!message.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = message,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onUnlock,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("device_lock_unlock_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Unlock", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun MainAppScaffold(viewModel: MessengerViewModel) {
    val currentTab by viewModel.currentTab.collectAsState()
    if (currentTab != MainTab.CHATS) {
        BackHandler { viewModel.setTab(MainTab.CHATS) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("main_scaffold"),
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(
                modifier = Modifier.testTag("bottom_navigation_bar"),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp
            ) {
                val itemColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NavigationBarItem(
                    selected = currentTab == MainTab.CHATS,
                    onClick = { viewModel.setTab(MainTab.CHATS) },
                    icon = {
                        Icon(
                            if (currentTab == MainTab.CHATS) Icons.Filled.Forum else Icons.Outlined.Forum,
                            contentDescription = "Chats"
                        )
                    },
                    label = { Text("Chats", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("nav_item_chats"),
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = currentTab == MainTab.SETTINGS,
                    onClick = { viewModel.setTab(MainTab.SETTINGS) },
                    icon = {
                        Icon(
                            if (currentTab == MainTab.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                            contentDescription = "Settings & Security"
                        )
                    },
                    label = { Text("Settings", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("nav_item_settings"),
                    colors = itemColors
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                MainTab.CHATS -> HomeScreen(viewModel = viewModel)
                MainTab.SETTINGS -> SettingsScreen(viewModel = viewModel)
            }
        }
    }
}
