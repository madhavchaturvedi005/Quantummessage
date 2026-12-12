package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.example.security.DeviceLockAuth
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel
import com.example.ui.viewmodel.OnboardingStep
import kotlinx.coroutines.delay

@Composable
fun OnboardingFlowScreen(
    viewModel: MessengerViewModel,
    onComplete: () -> Unit,
    onRequestNotificationPermission: () -> Unit = {},
    onRequestBluetoothPermission: () -> Unit = {},
    onRequestLocationPermission: () -> Unit = {}
) {
    val step by viewModel.onboardingStep.collectAsState()

    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "onboarding_transition"
    ) { currentStep ->
        when (currentStep) {
            OnboardingStep.SPLASH -> SplashScreen(onTimeout = {
                viewModel.setOnboardingStep(OnboardingStep.VALUE_PROP_1)
            })
            OnboardingStep.VALUE_PROP_1 -> ValuePropScreen(
                stepIndex = 1,
                title = "Works with no signal.",
                description = "Messages hop from phone to phone over Bluetooth — no internet, no cell tower, no server.",
                onNext = { viewModel.setOnboardingStep(OnboardingStep.VALUE_PROP_2) },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_BLUETOOTH) }
            )
            OnboardingStep.VALUE_PROP_2 -> ValuePropScreen(
                stepIndex = 2,
                title = "Every phone is a relay.",
                description = "If you're not in range of the person you're messaging, nearby phones quietly relay it for you.",
                onNext = { viewModel.setOnboardingStep(OnboardingStep.VALUE_PROP_3) },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_BLUETOOTH) }
            )
            OnboardingStep.VALUE_PROP_3 -> ValuePropScreen(
                stepIndex = 3,
                title = "Secured against tomorrow's computers, too.",
                description = "Your keys combine a quantum-random source with encryption designed to resist even quantum computers — not just today's threats.",
                onNext = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_BLUETOOTH) },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_BLUETOOTH) }
            )
            OnboardingStep.PERMISSIONS_BLUETOOTH -> SinglePermissionScreen(
                permissionName = "Bluetooth",
                reasonText = "We use Bluetooth to find and relay messages with nearby phones. Nothing is sent until you choose to message someone.",
                onAllow = {
                    // Launch the system dialog first; only then change screens.
                    // Doing both in the same frame was stopping the app.
                    runCatching { onRequestBluetoothPermission() }
                    viewModel.grantPermission("BLUETOOTH")
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_LOCATION)
                    }
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_LOCATION) }
            )
            OnboardingStep.PERMISSIONS_LOCATION -> SinglePermissionScreen(
                permissionName = "Location Access",
                reasonText = "Android requires location access to scan for nearby Bluetooth devices. We don't track or store your location.",
                onAllow = {
                    runCatching { onRequestLocationPermission() }
                    viewModel.grantPermission("LOCATION")
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_NOTIFICATIONS)
                    }
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_NOTIFICATIONS) }
            )
            OnboardingStep.PERMISSIONS_NOTIFICATIONS -> SinglePermissionScreen(
                permissionName = "Notifications",
                reasonText = "Get notified when someone messages you, even if the app is in the background.",
                onAllow = {
                    runCatching { onRequestNotificationPermission() }
                    viewModel.grantPermission("NOTIFICATIONS")
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        viewModel.setOnboardingStep(OnboardingStep.DEVICE_AUTH_SETUP)
                    }
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.DEVICE_AUTH_SETUP) }
            )
            OnboardingStep.DEVICE_AUTH_SETUP -> DeviceAuthSetupScreen(viewModel = viewModel)
            OnboardingStep.AUTH -> AuthScreen(viewModel = viewModel)
            OnboardingStep.PROFILE_SETUP -> ProfileSetupScreen(
                viewModel = viewModel,
                onContinue = {
                    viewModel.startKeyGeneration()
                }
            )
            OnboardingStep.KEY_GENERATION -> KeyGenScreen(
                viewModel = viewModel
            )
            OnboardingStep.COMPLETED -> FirstHomeEmptyScreen(
                onEnterApp = onComplete
            )
        }
    }
}

@Composable
private fun SplashScreen(onTimeout: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(1200)
        onTimeout()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "QUANTUM MESH",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "OFFLINE MESH PROTOCOL",
                fontSize = 12.sp,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ValuePropScreen(
    stepIndex: Int,
    title: String,
    description: String,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("value_prop_screen_$stepIndex")
    ) {
        // Skip link in top corner
        if (stepIndex < 3) {
            TextButton(
                onClick = onSkip,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("skip_button")
            ) {
                Text("Skip", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Center Content
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Monochrome thin-line icon graphics
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(64.dp)) {
                    val color = Color.Gray
                    val w = size.width
                    val h = size.height

                    when (stepIndex) {
                        1 -> { // Signal off icon
                            drawCircle(color = color, radius = w * 0.45f, style = Stroke(width = 1.5.dp.toPx()))
                            drawCircle(color = color, radius = w * 0.25f, style = Stroke(width = 1.5.dp.toPx()))
                            drawLine(color = color, start = Offset(0f, 0f), end = Offset(w, h), strokeWidth = 2.dp.toPx())
                        }
                        2 -> { // Mesh nodes icon
                            drawCircle(color = color, center = Offset(w * 0.2f, h * 0.3f), radius = 6.dp.toPx())
                            drawCircle(color = color, center = Offset(w * 0.8f, h * 0.3f), radius = 6.dp.toPx())
                            drawCircle(color = color, center = Offset(w * 0.5f, h * 0.8f), radius = 6.dp.toPx())
                            drawLine(color = color, start = Offset(w * 0.2f, h * 0.3f), end = Offset(w * 0.8f, h * 0.3f), strokeWidth = 1.5.dp.toPx())
                            drawLine(color = color, start = Offset(w * 0.2f, h * 0.3f), end = Offset(w * 0.5f, h * 0.8f), strokeWidth = 1.5.dp.toPx())
                            drawLine(color = color, start = Offset(w * 0.8f, h * 0.3f), end = Offset(w * 0.5f, h * 0.8f), strokeWidth = 1.5.dp.toPx())
                        }
                        else -> { // Lock graphic
                            drawRect(color = color, topLeft = Offset(w * 0.25f, h * 0.4f), size = androidx.compose.ui.geometry.Size(w * 0.5f, h * 0.5f), style = Stroke(width = 2.dp.toPx()))
                            drawCircle(color = color, center = Offset(w * 0.5f, h * 0.28f), radius = w * 0.18f, style = Stroke(width = 2.dp.toPx()))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = description,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Bottom section: Page indicator dots & Action button
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(horizontalArrangement = Arrangement.Center) {
                repeat(3) { idx ->
                    val isActive = (idx + 1) == stepIndex
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(if (isActive) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (isActive) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onNext,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("value_prop_next_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = if (stepIndex == 3) "Get started" else "Next",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            }
        }
    }
}

@Composable
private fun SinglePermissionScreen(
    permissionName: String,
    reasonText: String,
    onAllow: () -> Unit,
    onSkip: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("permission_screen_$permissionName")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(40.dp)) {
                    drawCircle(color = Color.Gray, radius = size.width / 2f, style = Stroke(width = 2.dp.toPx()))
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = permissionName,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = reasonText,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(
                onClick = onAllow,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("permission_allow_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Allow", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }

            Spacer(modifier = Modifier.height(8.dp))

            TextButton(
                onClick = onSkip,
                modifier = Modifier.testTag("permission_skip_btn")
            ) {
                Text("Not now", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun DeviceAuthSetupScreen(viewModel: MessengerViewModel) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var errorText by remember { mutableStateOf<String?>(null) }
    val hint = remember { DeviceLockAuth.statusMessage(context) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("device_auth_setup_screen")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Protect this app",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Use the PIN, pattern, or password already set on this phone to unlock QuantumMesh. " +
                    "You can change this later in Settings.",
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = hint,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (errorText != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorText ?: "",
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(
                onClick = {
                    if (activity == null) {
                        errorText = "Unable to open phone lock on this screen."
                        return@Button
                    }
                    val main = activity as? com.example.MainActivity
                    main?.suppressLockOnStop = true
                    DeviceLockAuth.authenticate(
                        activity = activity,
                        title = "Set up app lock",
                        subtitle = "Confirm with your phone PIN, pattern, or password",
                        onSuccess = {
                            main?.suppressLockOnStop = false
                            errorText = null
                            viewModel.completeDeviceAuthSetup()
                        },
                        onError = {
                            main?.suppressLockOnStop = false
                            errorText = it
                        },
                        onCanceled = { main?.suppressLockOnStop = false }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("device_auth_setup_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "Set up phone authentication",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            TextButton(
                onClick = { viewModel.skipDeviceAuthSetup() },
                modifier = Modifier.testTag("device_auth_skip_btn")
            ) {
                Text("Not now", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun AuthScreen(viewModel: MessengerViewModel) {
    val authState by viewModel.authUiState.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("auth_screen")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (authState.isSignUpMode) "Create your account." else "Welcome back.",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Sign in with email and password to sync your profile securely.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            OutlinedTextField(
                value = authState.email,
                onValueChange = viewModel::updateAuthEmail,
                label = { Text("Email") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_email_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = authState.password,
                onValueChange = viewModel::updateAuthPassword,
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_password_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                )
            )

            if (authState.errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = authState.errorMessage ?: "",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("auth_error_text")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(
                onClick = viewModel::toggleAuthMode,
                modifier = Modifier.testTag("auth_toggle_mode_btn")
            ) {
                Text(
                    text = if (authState.isSignUpMode) {
                        "Already have an account? Sign in"
                    } else {
                        "Need an account? Sign up"
                    },
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Button(
            onClick = viewModel::submitAuth,
            enabled = !authState.isLoading,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(52.dp)
                .testTag("auth_submit_btn"),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            shape = RoundedCornerShape(8.dp)
        ) {
            if (authState.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = if (authState.isSignUpMode) "Create account" else "Sign in",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ProfileSetupScreen(
    viewModel: MessengerViewModel,
    onContinue: () -> Unit
) {
    val nameInput by viewModel.setupNameInput.collectAsState()
    val avatarSelected by viewModel.setupAvatarSelected.collectAsState()
    val profileError by viewModel.profileError.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("profile_setup_screen")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Pick a username.",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Others can find and message you with @username.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            MonochromeAvatar(avatarId = avatarSelected, size = 80.dp)

            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(5) { idx ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .border(
                                width = if (avatarSelected == idx) 2.dp else 1.dp,
                                color = if (avatarSelected == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .clickable { viewModel.setupAvatarSelected.value = idx },
                        contentAlignment = Alignment.Center
                    ) {
                        MonochromeAvatar(avatarId = idx, size = 28.dp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            OutlinedTextField(
                value = nameInput,
                onValueChange = { viewModel.setupNameInput.value = it.filter { ch -> ch != ' ' } },
                label = { Text("Username") },
                placeholder = { Text("e.g. alex_7") },
                prefix = { Text("@") },
                singleLine = true,
                supportingText = {
                    Text("3–20 characters · letters, numbers, underscore")
                },
                isError = profileError != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_name_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )

            if (profileError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = profileError ?: "",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Button(
            onClick = onContinue,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(52.dp)
                .testTag("profile_continue_btn"),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text("Claim username", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun KeyGenScreen(
    viewModel: MessengerViewModel
) {
    val keyGenProgress by viewModel.keyGenProgress.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("key_gen_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = "Setting up your keys.",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = keyGenProgress.stepText,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (keyGenProgress.isOfflineNoticeShown) {
                Spacer(modifier = Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "No internet detected — quantum key material will sync next time you're online. You can still message using standard encryption for now.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FirstHomeEmptyScreen(
    onEnterApp: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .testTag("first_home_empty_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Radar / scanning motif icon
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(60.dp)) {
                    drawCircle(color = Color.Gray, radius = size.width * 0.45f, style = Stroke(width = 1.dp.toPx()))
                    drawCircle(color = Color.Gray, radius = size.width * 0.25f, style = Stroke(width = 1.dp.toPx()))
                    drawCircle(color = Color.Gray, radius = 4.dp.toPx())
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "No one nearby yet.",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Messages appear here once your phone finds someone in Bluetooth range.",
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onEnterApp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("enter_app_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Open Messenger", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
    }
}
