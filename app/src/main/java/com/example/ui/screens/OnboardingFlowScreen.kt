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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel
import com.example.ui.viewmodel.OnboardingStep
import kotlinx.coroutines.delay

@Composable
fun OnboardingFlowScreen(
    viewModel: MessengerViewModel,
    onComplete: () -> Unit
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
                    viewModel.grantPermission("BLUETOOTH")
                    viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_LOCATION)
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_LOCATION) }
            )
            OnboardingStep.PERMISSIONS_LOCATION -> SinglePermissionScreen(
                permissionName = "Location Access",
                reasonText = "Android requires location access to scan for nearby Bluetooth devices. We don't track or store your location.",
                onAllow = {
                    viewModel.grantPermission("LOCATION")
                    viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_NOTIFICATIONS)
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PERMISSIONS_NOTIFICATIONS) }
            )
            OnboardingStep.PERMISSIONS_NOTIFICATIONS -> SinglePermissionScreen(
                permissionName = "Notifications",
                reasonText = "Get notified when a message reaches you, even in the background.",
                onAllow = {
                    viewModel.grantPermission("NOTIFICATIONS")
                    viewModel.setOnboardingStep(OnboardingStep.PROFILE_SETUP)
                },
                onSkip = { viewModel.setOnboardingStep(OnboardingStep.PROFILE_SETUP) }
            )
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
private fun ProfileSetupScreen(
    viewModel: MessengerViewModel,
    onContinue: () -> Unit
) {
    val nameInput by viewModel.setupNameInput.collectAsState()
    val avatarSelected by viewModel.setupAvatarSelected.collectAsState()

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
                text = "Choose a name.",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "No phone number or email required.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Avatar picker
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
                onValueChange = { viewModel.setupNameInput.value = it },
                label = { Text("Display Name") },
                placeholder = { Text("e.g. Alex, Node-7, Traveler") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_name_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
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
            Text("Continue", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
