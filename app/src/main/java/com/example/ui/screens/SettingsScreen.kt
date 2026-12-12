package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.MonochromeAvatar
import com.example.ui.viewmodel.MessengerViewModel

@Composable
fun SettingsScreen(
    viewModel: MessengerViewModel
) {
    val userProfile by viewModel.userProfile.collectAsState()
    val permissionState by viewModel.permissionState.collectAsState()
    val firebaseUser by viewModel.firebaseUser.collectAsState()
    val cloudProfile by viewModel.cloudProfile.collectAsState()
    val meshEnabled by viewModel.meshEnabled.collectAsState()
    val deviceLockEnabled by viewModel.deviceLockEnabled.collectAsState()
    val deviceLockMessage by viewModel.deviceLockMessage.collectAsState()
    val statusMsg by viewModel.statusMessage.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? androidx.fragment.app.FragmentActivity

    var isEditingName by remember { mutableStateOf(false) }
    var editNameInput by remember(userProfile) { mutableStateOf(userProfile?.displayName ?: "") }

    val entropyBalance = userProfile?.qrngEntropyBalance ?: 0
    val messagesRemaining = (entropyBalance / 16).coerceAtLeast(0)
    val securityState = viewModel.getSecurityState(entropyBalance)

    val fingerprint = remember(userProfile) {
        if (userProfile?.kyberPublicKey.isNullOrBlank()) "MLKEM512:PENDING"
        else viewModel.computeKyberFingerprint(userProfile!!.kyberPublicKey)
    }

    var isExplainerExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("settings_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Profile Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_settings_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Local Profile",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonochromeAvatar(avatarId = userProfile?.avatarId ?: 0, size = 56.dp)
                        Spacer(modifier = Modifier.width(16.dp))

                        if (isEditingName) {
                            Column(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = editNameInput,
                                    onValueChange = { editNameInput = it },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier.fillMaxWidth().testTag("edit_profile_name_input")
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row {
                                    Button(
                                        onClick = {
                                            viewModel.updateProfileName(editNameInput)
                                            isEditingName = false
                                        },
                                        modifier = Modifier.height(36.dp).testTag("save_name_btn"),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text("Save", fontSize = 12.sp)
                                    }
                                }
                            }
                        } else {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "@${cloudProfile?.username ?: userProfile?.username?.ifBlank { "username" } ?: "username"}",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = firebaseUser?.email ?: "Not signed in",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "Edit",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable { isEditingName = true }
                                    .padding(8.dp)
                                    .testTag("edit_name_btn")
                            )
                        }
                    }
                }
            }


            Spacer(modifier = Modifier.height(20.dp))

            // Security & Cryptography Spec Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("security_spec_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Lock",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "ML-KEM-512 + QRNG Protocol",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Messages use real ML-KEM-512 (Kyber) key encapsulation, AES-256-GCM, and ANU quantum-random key material.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(12.dp)
                    ) {
                        Column {
                            Text(
                                text = "Security State",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = securityState.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = securityState.disclosure,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Local Keypair Fingerprint
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("key_fingerprint_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Local Keypair Fingerprint",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = fingerprint,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Algorithm: ML-KEM-512 (NIST FIPS 203) + AES-256-GCM payload cipher.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Storage & QRNG Key Reserve Card (Spec requirement)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("qrng_reserve_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Quantum Key Material Reserve",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Quantum key reserve: enough for ~$messagesRemaining more messages",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "Current pool balance: $entropyBalance bytes cached from ANU Quantum API",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { viewModel.fetchQrngEntropy() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("refresh_qrng_btn"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text("Refresh ANU QRNG entropy")
                    }

                    if (statusMsg != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = statusMsg ?: "",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("device_lock_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Phone Authentication",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (deviceLockEnabled) {
                                    "ON — unlock QuantumMesh with your phone PIN, pattern, or password."
                                } else {
                                    "OFF — set up lock using the PIN, pattern, or password already on this phone."
                                },
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Switch(
                            checked = deviceLockEnabled,
                            onCheckedChange = { enable ->
                                val act = activity
                                if (act == null) {
                                    viewModel.setDeviceLockMessage("Unable to open phone lock here.")
                                    return@Switch
                                }
                                val main = act as? com.example.MainActivity
                                main?.suppressLockOnStop = true
                                if (enable) {
                                    com.example.security.DeviceLockAuth.authenticate(
                                        activity = act,
                                        title = "Enable app lock",
                                        subtitle = "Confirm with your phone PIN, pattern, or password",
                                        onSuccess = {
                                            main?.suppressLockOnStop = false
                                            viewModel.enableDeviceLock()
                                        },
                                        onError = {
                                            main?.suppressLockOnStop = false
                                            viewModel.setDeviceLockMessage(it)
                                        },
                                        onCanceled = { main?.suppressLockOnStop = false }
                                    )
                                } else {
                                    com.example.security.DeviceLockAuth.authenticate(
                                        activity = act,
                                        title = "Disable app lock",
                                        subtitle = "Confirm with your phone PIN, pattern, or password",
                                        onSuccess = {
                                            main?.suppressLockOnStop = false
                                            viewModel.disableDeviceLock()
                                        },
                                        onError = {
                                            main?.suppressLockOnStop = false
                                            viewModel.setDeviceLockMessage(it)
                                        },
                                        onCanceled = { main?.suppressLockOnStop = false }
                                    )
                                }
                            },
                            modifier = Modifier.testTag("device_lock_switch")
                        )
                    }
                    if (deviceLockMessage != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = deviceLockMessage ?: "",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mesh_relay_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bluetooth Mesh (experimental)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (meshEnabled) {
                                "ON — offline messages hop over Bluetooth. Uses background BLE and more battery."
                            } else {
                                "OFF — Firebase only. Chats stay fast; offline you can still read saved messages."
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Switch(
                        checked = meshEnabled,
                        onCheckedChange = { viewModel.setMeshRelayEnabled(it) },
                        modifier = Modifier.testTag("mesh_relay_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Expandable "What does this mean?" Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExplainerExpanded = !isExplainerExpanded }
                    .testTag("what_does_this_mean_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "What does this cryptography mean?",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = if (isExplainerExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Expand",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    AnimatedVisibility(visible = isExplainerExpanded) {
                        Column(modifier = Modifier.padding(top = 16.dp)) {
                            Text(
                                text = "1. Post-Quantum Lattice Encryption (Kyber)\n" +
                                        "Standard RSA and ECC encryption can theoretically be broken by future quantum computers running Shor's algorithm. Kyber is a NIST-standardized algorithm based on hard lattice problems that resists attacks from future quantum computers.",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "2. Quantum Random Number Generation (QRNG)\n" +
                                        "Classical pseudo-random numbers follow deterministic mathematical rules. When online, this app pre-fetches true non-deterministic random bits from physical quantum processes (ANU Quantum Optics Lab) to mix into key derivation.",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "3. Honest Security Disclosures\n" +
                                        "If your device is offline and the pre-fetched quantum entropy reserve is empty, the app automatically falls back to local hardware CSPRNG randomness and tells you plainly — your messages remain encrypted, but without the additional quantum entropy layer.",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Permissions Status List
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("permissions_status_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "System Permissions",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    PermissionRow("Bluetooth Mesh Relay", permissionState.bluetoothGranted)
                    PermissionRow("Location (Android Scan Requirement)", permissionState.locationGranted)
                    PermissionRow("Background Notifications", permissionState.notificationsGranted)
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // About Section
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_app_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "About QuantumMesh",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Version 1.0.0",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "Designed for disaster zones, remote areas, and offline communication. Operates phone-to-phone via BLE mesh transport with Kyber-512 KEM and QRNG entropy.",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (firebaseUser != null) {
                Spacer(modifier = Modifier.height(24.dp))
                OutlinedButton(
                    onClick = { viewModel.signOut() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sign_out_btn"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                ) {
                    Text("Sign out", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    isGranted: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = if (isGranted) "Granted (Active)" else "Not granted",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
