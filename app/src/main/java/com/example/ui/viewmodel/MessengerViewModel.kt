package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.KyberEngine
import com.example.crypto.QrngSecurityState
import com.example.data.MessengerRepository
import com.example.data.db.AppDatabase
import com.example.data.db.MeshPeerEntity
import com.example.data.db.MessageEntity
import com.example.data.db.UserProfileEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class OnboardingStep {
    SPLASH,
    VALUE_PROP_1,
    VALUE_PROP_2,
    VALUE_PROP_3,
    PERMISSIONS_BLUETOOTH,
    PERMISSIONS_LOCATION,
    PERMISSIONS_NOTIFICATIONS,
    PROFILE_SETUP,
    KEY_GENERATION,
    COMPLETED
}

enum class MainTab {
    CHATS,
    SETTINGS
}

data class PermissionState(
    val bluetoothGranted: Boolean = false,
    val locationGranted: Boolean = false,
    val notificationsGranted: Boolean = false
)

data class KeyGenProgress(
    val stepText: String = "Generating your encryption keypair…",
    val progressFraction: Float = 0.2f,
    val isOfflineNoticeShown: Boolean = false
)

class MessengerViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    val repository = MessengerRepository(db, viewModelScope)

    // Flow states
    val userProfile: StateFlow<UserProfileEntity?> = repository.userProfileFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val allPeers: StateFlow<List<MeshPeerEntity>> = repository.allPeersFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Onboarding Navigation state
    private val _onboardingStep = MutableStateFlow(OnboardingStep.SPLASH)
    val onboardingStep: StateFlow<OnboardingStep> = _onboardingStep.asStateFlow()

    // Main App Navigation state
    private val _currentTab = MutableStateFlow(MainTab.CHATS)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    // Active Chat state
    private val _activePeerId = MutableStateFlow<String?>(null)
    val activePeerId: StateFlow<String?> = _activePeerId.asStateFlow()

    val activeMessages: StateFlow<List<MessageEntity>> = _activePeerId.flatMapLatest { peerId ->
        if (peerId == null) flowOf(emptyList()) else repository.getMessagesForPeerFlow(peerId)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Permission states
    private val _permissionState = MutableStateFlow(PermissionState())
    val permissionState: StateFlow<PermissionState> = _permissionState.asStateFlow()

    // Key Generation process state
    private val _keyGenProgress = MutableStateFlow(KeyGenProgress())
    val keyGenProgress: StateFlow<KeyGenProgress> = _keyGenProgress.asStateFlow()

    // Setup input state
    var setupNameInput = MutableStateFlow("")
    var setupAvatarSelected = MutableStateFlow(0)

    // Search query for chat list
    var searchQuery = MutableStateFlow("")

    // QRNG Refresh Status message
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.initializeApp()
            val profile = db.messengerDao().getUserProfile()
            if (profile?.isSetupComplete == true) {
                _onboardingStep.value = OnboardingStep.COMPLETED
            }
        }
    }

    fun setOnboardingStep(step: OnboardingStep) {
        _onboardingStep.value = step
    }

    fun grantPermission(type: String) {
        when (type) {
            "BLUETOOTH" -> _permissionState.value = _permissionState.value.copy(bluetoothGranted = true)
            "LOCATION" -> _permissionState.value = _permissionState.value.copy(locationGranted = true)
            "NOTIFICATIONS" -> _permissionState.value = _permissionState.value.copy(notificationsGranted = true)
        }
    }

    fun startKeyGeneration() {
        _onboardingStep.value = OnboardingStep.KEY_GENERATION
        viewModelScope.launch {
            _keyGenProgress.value = KeyGenProgress("Generating your encryption keypair…", 0.3f, false)
            delay(1200)
            _keyGenProgress.value = KeyGenProgress("Fetching quantum-random key material…", 0.6f, false)
            
            // Try QRNG online fetch
            val fetched = repository.fetchQrngEntropyOnline()
            delay(1000)

            val isOffline = !fetched
            _keyGenProgress.value = KeyGenProgress(
                stepText = "Finishing setup…",
                progressFraction = 0.9f,
                isOfflineNoticeShown = isOffline
            )
            delay(1000)

            repository.completeProfileSetup(setupNameInput.value, setupAvatarSelected.value)
            _onboardingStep.value = OnboardingStep.COMPLETED
        }
    }

    fun setTab(tab: MainTab) {
        _currentTab.value = tab
    }

    fun openChat(peerId: String) {
        _activePeerId.value = peerId
        viewModelScope.launch {
            repository.clearUnreadCount(peerId)
        }
    }

    fun closeChat() {
        _activePeerId.value = null
    }

    fun sendMessage(content: String) {
        val peerId = _activePeerId.value ?: return
        if (content.isBlank()) return

        viewModelScope.launch {
            repository.sendMessage(peerId, content)
        }
    }

    fun fetchQrngEntropy() {
        viewModelScope.launch {
            _statusMessage.value = "Contacting ANU Quantum API…"
            val success = repository.fetchQrngEntropyOnline()
            if (success) {
                _statusMessage.value = "Quantum entropy pool refreshed (+32 bytes)"
            } else {
                _statusMessage.value = "Offline — using CSPRNG fallback until reconnected"
            }
            delay(3000)
            _statusMessage.value = null
        }
    }

    fun discoverNewMeshPeer(name: String) {
        viewModelScope.launch {
            val peer = repository.discoverNewMeshNode(name)
            openChat(peer.peerId)
            setTab(MainTab.CHATS)
        }
    }

    fun updateProfileName(newName: String) {
        viewModelScope.launch {
            val avatar = userProfile.value?.avatarId ?: 0
            repository.completeProfileSetup(newName, avatar)
        }
    }

    fun computeKyberFingerprint(pubKey: String): String {
        return KyberEngine.computeFingerprint(pubKey)
    }

    fun getSecurityState(entropyBalance: Int): QrngSecurityState {
        return repository.evaluateSecurityState(entropyBalance)
    }
}
