package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.QuantumMeshApp
import com.example.crypto.KyberEngine
import com.example.crypto.QrngSecurityState
import com.example.data.FirebaseAuthRepository
import com.example.data.HybridMessagingController
import com.example.data.MessengerRepository
import com.example.data.cloud.ChatRepository
import com.example.data.cloud.CloudConversation
import com.example.data.cloud.CloudMessage
import com.example.data.cloud.CloudUser
import com.example.data.cloud.ConversationIds
import com.example.data.cloud.UserDirectoryRepository
import com.example.data.db.AppDatabase
import com.example.data.db.UserProfileEntity
import com.example.notifications.ActiveChatTracker
import com.example.notifications.FcmTokenRepository
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    DEVICE_AUTH_SETUP,
    AUTH,
    PROFILE_SETUP,
    KEY_GENERATION,
    COMPLETED
}

data class AuthUiState(
    val email: String = "",
    val password: String = "",
    val isSignUpMode: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

enum class MainTab {
    CHATS,
    SETTINGS
}

/** Full-screen flows shown above the main tabs / chat. */
enum class Overlay {
    NONE,
    NEW_GROUP,
    GROUP_INFO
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
    private val app = application as QuantumMeshApp
    val repository = MessengerRepository(
        database = db,
        scope = viewModelScope,
        meshManagerOverride = app.meshNetworkManager
    )
    private val authRepository = FirebaseAuthRepository()
    private val userDirectory = UserDirectoryRepository()
    private val chatRepository = ChatRepository()
    private val imageAttachments = com.example.data.media.ImageAttachments(application, chatRepository)
    private val _imageSending = MutableStateFlow(false)
    val imageSending: StateFlow<Boolean> = _imageSending.asStateFlow()
    private val fcmTokenRepository = FcmTokenRepository()
    private val hybrid = HybridMessagingController(
        context = application,
        db = db,
        chatRepository = chatRepository,
        messengerRepository = repository,
        meshManager = app.meshNetworkManager,
        scope = viewModelScope
    )
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val userProfile: StateFlow<UserProfileEntity?> = repository.userProfileFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val firebaseUser: StateFlow<FirebaseUser?> = authRepository.authState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = authRepository.currentUser
        )

    private val _cloudProfile = MutableStateFlow<CloudUser?>(null)
    val cloudProfile: StateFlow<CloudUser?> = _cloudProfile.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val conversations: StateFlow<List<CloudConversation>> = firebaseUser
        .flatMapLatest { user ->
            val cloud = if (user == null) flowOf(emptyList()) else chatRepository.observeConversations()
            hybrid.observeMergedConversations(cloud)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _onboardingStep = MutableStateFlow(OnboardingStep.SPLASH)
    val onboardingStep: StateFlow<OnboardingStep> = _onboardingStep.asStateFlow()

    private val _isBootstrapping = MutableStateFlow(true)
    val isBootstrapping: StateFlow<Boolean> = _isBootstrapping.asStateFlow()

    private val _currentTab = MutableStateFlow(MainTab.CHATS)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _activeConversation = MutableStateFlow<CloudConversation?>(null)
    val activeConversation: StateFlow<CloudConversation?> = _activeConversation.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeMessages: StateFlow<List<CloudMessage>> = combine(
        _activeConversationId,
        firebaseUser,
        userProfile
    ) { id, user, profile ->
        Triple(id, user?.uid, profile?.kyberPrivateKey)
    }.flatMapLatest { (id, uid, priv) ->
        if (id == null || uid.isNullOrBlank() || priv.isNullOrBlank()) {
            flowOf(emptyList())
        } else {
            hybrid.observeConversationMessages(id, uid, priv)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _permissionState = MutableStateFlow(PermissionState())
    val permissionState: StateFlow<PermissionState> = _permissionState.asStateFlow()

    private val _keyGenProgress = MutableStateFlow(KeyGenProgress())
    val keyGenProgress: StateFlow<KeyGenProgress> = _keyGenProgress.asStateFlow()

    private val _authUiState = MutableStateFlow(AuthUiState())
    val authUiState: StateFlow<AuthUiState> = _authUiState.asStateFlow()

    private val _profileError = MutableStateFlow<String?>(null)
    val profileError: StateFlow<String?> = _profileError.asStateFlow()

    private val _userSearchResults = MutableStateFlow<List<CloudUser>>(emptyList())
    val userSearchResults: StateFlow<List<CloudUser>> = _userSearchResults.asStateFlow()

    private val _isSearchingUsers = MutableStateFlow(false)
    val isSearchingUsers: StateFlow<Boolean> = _isSearchingUsers.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _peerKeyWarning = MutableStateFlow<String?>(null)
    val peerKeyWarning: StateFlow<String?> = _peerKeyWarning.asStateFlow()

    private val _meshEnabled = MutableStateFlow(false)
    val meshEnabled: StateFlow<Boolean> = _meshEnabled.asStateFlow()

    private val _deviceLockEnabled = MutableStateFlow(false)
    val deviceLockEnabled: StateFlow<Boolean> = _deviceLockEnabled.asStateFlow()

    /** False until user unlocks with phone PIN/pattern/password when lock is enabled. */
    private val _deviceUnlocked = MutableStateFlow(true)
    val deviceUnlocked: StateFlow<Boolean> = _deviceUnlocked.asStateFlow()

    private val _deviceLockMessage = MutableStateFlow<String?>(null)
    val deviceLockMessage: StateFlow<String?> = _deviceLockMessage.asStateFlow()

    private val _transportHint = MutableStateFlow<String?>(null)
    val transportHint: StateFlow<String?> = _transportHint.asStateFlow()

    var setupNameInput = MutableStateFlow("")
    var setupAvatarSelected = MutableStateFlow(0)
    var searchQuery = MutableStateFlow("")

    private val _overlay = MutableStateFlow(Overlay.NONE)
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()

    private val _groupBusy = MutableStateFlow(false)
    val groupBusy: StateFlow<Boolean> = _groupBusy.asStateFlow()

    private val _groupError = MutableStateFlow<String?>(null)
    val groupError: StateFlow<String?> = _groupError.asStateFlow()

    /** Group members whose key changed since we last saw it (uid -> username). */
    private var pendingGroupKeyChanges: Map<String, String> = emptyMap()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()
    private var statusClearJob: Job? = null

    private fun flashStatus(message: String) {
        _statusMessage.value = message
        statusClearJob?.cancel()
        statusClearJob = viewModelScope.launch {
            delay(3000)
            if (_statusMessage.value == message) _statusMessage.value = null
        }
    }

    private var searchJob: Job? = null
    private var ignoreAuthRouteUntil = 0L

    init {
        viewModelScope.launch {
            repository.initializeApp()
            val profile = db.messengerDao().getUserProfile()
            if (profile != null) {
                QuantumMeshApp.instance.updateLocalKeys(profile.kyberPublicKey, profile.kyberPrivateKey)
            }
            hybrid.start()
            // Read after start() so one-time mesh-off migration is applied.
            _meshEnabled.value = hybrid.isMeshEnabled()
            _deviceLockEnabled.value = prefs.getBoolean(KEY_DEVICE_LOCK, false)
            if (_deviceLockEnabled.value) {
                _deviceUnlocked.value = false
            }
            routeFromLocalState()
            _isBootstrapping.value = false
            refreshCloudProfileAndRoute()
            repository.publishLocalPublicKey()
        }
        viewModelScope.launch {
            firebaseUser.collect {
                if (_isBootstrapping.value || System.currentTimeMillis() < ignoreAuthRouteUntil) return@collect
                refreshCloudProfileAndRoute()
            }
        }
        viewModelScope.launch {
            userProfile.collect { profile ->
                if (profile != null) {
                    QuantumMeshApp.instance.updateLocalKeys(profile.kyberPublicKey, profile.kyberPrivateKey)
                }
            }
        }
        viewModelScope.launch {
            conversations.collect { list ->
                val active = _activeConversation.value ?: return@collect
                if (!active.isGroup) return@collect
                val fresh = list.find { it.id == active.id } ?: return@collect
                if (fresh.members != active.members || fresh.groupName != active.groupName ||
                    fresh.admins != active.admins
                ) {
                    _activeConversation.value = fresh
                }
            }
        }
        viewModelScope.launch {
            app.meshNetworkManager.statusEvents.collect { event ->
                if (_meshEnabled.value) {
                    _transportHint.value = event
                }
            }
        }
    }

    private fun hasCompletedIntro(): Boolean =
        prefs.getBoolean(KEY_INTRO_DONE, false)

    private fun markIntroDone() {
        prefs.edit { putBoolean(KEY_INTRO_DONE, true) }
    }

    private fun isSetupComplete(local: UserProfileEntity?): Boolean =
        local?.isSetupComplete == true && !local.username.isNullOrBlank()

    private suspend fun routeFromLocalState() {
        val local = db.messengerDao().getUserProfile()
        val signedIn = authRepository.currentUser != null

        when {
            signedIn && isSetupComplete(local) -> {
                markIntroDone()
                _onboardingStep.value = OnboardingStep.COMPLETED
            }
            signedIn -> {
                markIntroDone()
                _onboardingStep.value = OnboardingStep.PROFILE_SETUP
            }
            hasCompletedIntro() || isSetupComplete(local) -> {
                markIntroDone()
                _onboardingStep.value = OnboardingStep.AUTH
            }
            else -> {
                _onboardingStep.value = OnboardingStep.SPLASH
            }
        }
    }

    private suspend fun refreshCloudProfileAndRoute() {
        val local = db.messengerDao().getUserProfile()
        val signedIn = authRepository.currentUser != null

        if (!signedIn) {
            _cloudProfile.value = null
            ActiveChatTracker.setActiveConversation(null)
            if (isSetupComplete(local) || hasCompletedIntro()) {
                if (_onboardingStep.value != OnboardingStep.AUTH) {
                    _onboardingStep.value = OnboardingStep.AUTH
                }
            }
            return
        }

        if (isSetupComplete(local)) {
            markIntroDone()
            if (_onboardingStep.value != OnboardingStep.KEY_GENERATION) {
                _onboardingStep.value = OnboardingStep.COMPLETED
            }
        } else if (_onboardingStep.value == OnboardingStep.SPLASH ||
            _onboardingStep.value == OnboardingStep.VALUE_PROP_1 ||
            _onboardingStep.value == OnboardingStep.VALUE_PROP_2 ||
            _onboardingStep.value == OnboardingStep.VALUE_PROP_3 ||
            _onboardingStep.value == OnboardingStep.PERMISSIONS_BLUETOOTH ||
            _onboardingStep.value == OnboardingStep.PERMISSIONS_LOCATION ||
            _onboardingStep.value == OnboardingStep.PERMISSIONS_NOTIFICATIONS
        ) {
            markIntroDone()
            _onboardingStep.value = OnboardingStep.PROFILE_SETUP
        }

        runCatching { fcmTokenRepository.syncCurrentToken() }
        repository.ensureMlKemKeys()
        repository.publishLocalPublicKey()
        val cloud = userDirectory.getCurrentUserProfile()
        _cloudProfile.value = cloud
        if (cloud != null) {
            repository.completeProfileSetup(cloud.username, cloud.displayName, cloud.avatarId)
            markIntroDone()
            if (_onboardingStep.value != OnboardingStep.COMPLETED &&
                _onboardingStep.value != OnboardingStep.KEY_GENERATION
            ) {
                _onboardingStep.value = OnboardingStep.COMPLETED
            }
        } else if (isSetupComplete(db.messengerDao().getUserProfile())) {
            markIntroDone()
            _onboardingStep.value = OnboardingStep.COMPLETED
        }
    }

    companion object {
        private const val PREFS_NAME = "quantum_mesh_prefs"
        private const val KEY_INTRO_DONE = "onboarding_intro_done"
        const val KEY_DEVICE_LOCK = "device_lock_enabled"
    }

    fun enableDeviceLock() {
        prefs.edit { putBoolean(KEY_DEVICE_LOCK, true) }
        _deviceLockEnabled.value = true
        _deviceUnlocked.value = true
        _deviceLockMessage.value = "Phone lock enabled for QuantumMesh"
        viewModelScope.launch {
            delay(2500)
            if (_deviceLockMessage.value?.contains("Phone lock") == true) {
                _deviceLockMessage.value = null
            }
        }
    }

    fun disableDeviceLock() {
        prefs.edit { putBoolean(KEY_DEVICE_LOCK, false) }
        _deviceLockEnabled.value = false
        _deviceUnlocked.value = true
        _deviceLockMessage.value = "Phone lock disabled"
        viewModelScope.launch {
            delay(2500)
            if (_deviceLockMessage.value?.contains("Phone lock") == true) {
                _deviceLockMessage.value = null
            }
        }
    }

    fun markDeviceUnlocked() {
        _deviceUnlocked.value = true
        _deviceLockMessage.value = null
    }

    fun lockSessionIfNeeded() {
        if (_deviceLockEnabled.value) {
            _deviceUnlocked.value = false
        }
    }

    fun setDeviceLockMessage(message: String?) {
        _deviceLockMessage.value = message
    }

    fun skipDeviceAuthSetup() {
        setOnboardingStep(OnboardingStep.AUTH)
    }

    fun completeDeviceAuthSetup() {
        enableDeviceLock()
        setOnboardingStep(OnboardingStep.AUTH)
    }

    fun updateAuthEmail(email: String) {
        _authUiState.value = _authUiState.value.copy(email = email, errorMessage = null)
    }

    fun updateAuthPassword(password: String) {
        _authUiState.value = _authUiState.value.copy(password = password, errorMessage = null)
    }

    fun toggleAuthMode() {
        _authUiState.value = _authUiState.value.copy(
            isSignUpMode = !_authUiState.value.isSignUpMode,
            errorMessage = null
        )
    }

    fun submitAuth() {
        val state = _authUiState.value
        val email = state.email.trim()
        val password = state.password
        if (email.isBlank() || password.length < 6) {
            _authUiState.value = state.copy(
                errorMessage = "Enter a valid email and a password of at least 6 characters."
            )
            return
        }

        viewModelScope.launch {
            _authUiState.value = state.copy(isLoading = true, errorMessage = null)
            val result = if (state.isSignUpMode) {
                authRepository.signUp(email, password)
            } else {
                authRepository.signIn(email, password)
            }
            result.onSuccess {
                _authUiState.value = _authUiState.value.copy(isLoading = false, password = "")
                markIntroDone()
                val cloud = userDirectory.getCurrentUserProfile()
                _cloudProfile.value = cloud
                if (cloud != null) {
                    repository.completeProfileSetup(cloud.username, cloud.displayName, cloud.avatarId)
                    _onboardingStep.value = OnboardingStep.COMPLETED
                } else {
                    _onboardingStep.value = OnboardingStep.PROFILE_SETUP
                }
            }.onFailure { error ->
                _authUiState.value = _authUiState.value.copy(
                    isLoading = false,
                    errorMessage = error.message ?: "Authentication failed."
                )
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            ignoreAuthRouteUntil = System.currentTimeMillis() + 1500
            runCatching { fcmTokenRepository.clearCurrentToken() }
            authRepository.signOut()
            runCatching { imageAttachments.clearCache() }
            _cloudProfile.value = null
            _userSearchResults.value = emptyList()
            _activeConversationId.value = null
            _activeConversation.value = null
            ActiveChatTracker.setActiveConversation(null)
            markIntroDone()
            _onboardingStep.value = OnboardingStep.AUTH
            _currentTab.value = MainTab.CHATS
        }
    }

    fun setOnboardingStep(step: OnboardingStep) {
        when (step) {
            OnboardingStep.AUTH,
            OnboardingStep.PROFILE_SETUP,
            OnboardingStep.KEY_GENERATION,
            OnboardingStep.COMPLETED -> markIntroDone()
            else -> Unit
        }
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
        val username = setupNameInput.value.trim()
        userDirectory.validateUsername(username)?.let {
            _profileError.value = it
            return
        }
        _profileError.value = null
        _onboardingStep.value = OnboardingStep.KEY_GENERATION

        viewModelScope.launch {
            val keys = repository.ensureMlKemKeys()
            _keyGenProgress.value = KeyGenProgress("Claiming your username…", 0.25f, false)
            val claim = userDirectory.claimUsername(
                rawUsername = username,
                displayName = username,
                avatarId = setupAvatarSelected.value,
                kyberPublicKey = keys?.kyberPublicKey.orEmpty(),
                kyberFingerprint = keys?.kyberPublicKey?.let { KyberEngine.computeFingerprint(it) }.orEmpty(),
                kemAlg = "ML-KEM-512"
            )
            claim.onFailure { error ->
                _profileError.value = error.message ?: "Could not claim username."
                _onboardingStep.value = OnboardingStep.PROFILE_SETUP
                return@launch
            }

            val cloudUser = claim.getOrNull()
            _cloudProfile.value = cloudUser

            _keyGenProgress.value = KeyGenProgress("Generating ML-KEM-512 keypair…", 0.55f, false)
            delay(600)
            _keyGenProgress.value = KeyGenProgress("Fetching quantum-random key material…", 0.75f, false)
            val fetched = repository.fetchQrngEntropyOnline()
            delay(700)

            _keyGenProgress.value = KeyGenProgress(
                stepText = "Finishing setup…",
                progressFraction = 0.95f,
                isOfflineNoticeShown = !fetched
            )
            delay(600)

            repository.completeProfileSetup(
                username = username,
                displayName = username,
                avatarId = setupAvatarSelected.value
            )
            runCatching { fcmTokenRepository.syncCurrentToken() }
            markIntroDone()
            _onboardingStep.value = OnboardingStep.COMPLETED
        }
    }

    fun setTab(tab: MainTab) {
        _currentTab.value = tab
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _userSearchResults.value = emptyList()
            _isSearchingUsers.value = false
            return
        }
        searchJob = viewModelScope.launch {
            _isSearchingUsers.value = true
            delay(300)
            val result = userDirectory.searchUsers(query)
            _userSearchResults.value = result.getOrDefault(emptyList())
            _isSearchingUsers.value = false
        }
    }

    fun startChatWithUser(user: CloudUser) {
        viewModelScope.launch {
            val me = _cloudProfile.value ?: userDirectory.getCurrentUserProfile()
            if (me == null) {
                _chatError.value = "Set up your username first."
                return@launch
            }
            _chatError.value = null
            // Open immediately with deterministic id so UI doesn't wait on Firestore
            // (and a late getOrCreate can't yank the user into another chat).
            val conversationId = ConversationIds.forUsers(me.uid, user.uid)
            openConversation(
                CloudConversation(
                    id = conversationId,
                    otherUid = user.uid,
                    otherUsername = user.username,
                    otherAvatarId = user.avatarId,
                    lastMessageText = "",
                    lastMessageAt = 0L,
                    otherKyberFingerprint = user.kyberFingerprint
                )
            )
            searchQuery.value = ""
            _userSearchResults.value = emptyList()
            setTab(MainTab.CHATS)

            // Refresh peer key + ensure conversation doc exists in background.
            val fresh = runCatching { userDirectory.getUser(user.uid) }.getOrNull() ?: user
            if (fresh.kyberPublicKey.isNotBlank()) {
                val cached = repository.cachePeerKey(
                    uid = fresh.uid,
                    username = fresh.username,
                    publicKey = fresh.kyberPublicKey,
                    fingerprint = fresh.kyberFingerprint,
                    kemAlg = fresh.kemAlg
                )
                if (_activeConversationId.value == conversationId && cached.keyChangedWarning) {
                    _peerKeyWarning.value =
                        "Warning: @${fresh.username}'s encryption key changed. Verify fingerprint ${cached.kyberFingerprint}."
                    _activeConversation.value = _activeConversation.value?.copy(
                        otherKyberFingerprint = cached.kyberFingerprint,
                        keyChangedWarning = true
                    )
                }
            }
            chatRepository.getOrCreateConversation(me, fresh)
                .onFailure { error ->
                    if (_activeConversationId.value == conversationId) {
                        _chatError.value = error.message ?: "Could not start chat."
                    }
                }
        }
    }

    fun openConversation(conversation: CloudConversation) {
        val openedId = conversation.id
        // Set id first so message flow never briefly binds to the wrong chat.
        _activeConversationId.value = openedId
        _activeConversation.value = conversation
        ActiveChatTracker.setActiveConversation(openedId)
        _chatError.value = null
        _peerKeyWarning.value = null
        _transportHint.value = when {
            !com.example.data.NetworkConnectivity.isOnline(getApplication()) ->
                "Offline · showing saved messages"
            conversation.isGroup ->
                "Group · end-to-end encrypted for ${conversation.members.size} members"
            hybrid.isMeshEnabled() ->
                "Encrypted end-to-end · cloud + mesh"
            else ->
                "Encrypted end-to-end · Firebase"
        }
        viewModelScope.launch {
            runCatching { hybrid.cacheConversation(conversation) }
            // Prefer cached peer key offline; only hit network when online.
            val cachedKey = runCatching { repository.getCachedPeerKey(conversation.otherUid) }.getOrNull()
            if (cachedKey != null && _activeConversationId.value == openedId) {
                _activeConversation.value = conversation.copy(
                    otherKyberFingerprint = cachedKey.kyberFingerprint.ifBlank {
                        conversation.otherKyberFingerprint
                    },
                    keyChangedWarning = cachedKey.keyChangedWarning
                )
                if (cachedKey.keyChangedWarning) {
                    _peerKeyWarning.value =
                        "Peer key changed. Verify ${cachedKey.kyberFingerprint} before trusting new messages."
                }
            }
            if (conversation.otherUid.isNotBlank() &&
                com.example.data.NetworkConnectivity.isOnline(getApplication())
            ) {
                val remote = runCatching { userDirectory.getUser(conversation.otherUid) }.getOrNull()
                // Guard against race: user may have switched chats while this fetch was in flight.
                if (_activeConversationId.value != openedId) return@launch
                if (remote != null && remote.kyberPublicKey.isNotBlank()) {
                    val cached = repository.cachePeerKey(
                        uid = remote.uid,
                        username = remote.username,
                        publicKey = remote.kyberPublicKey,
                        fingerprint = remote.kyberFingerprint,
                        kemAlg = remote.kemAlg
                    )
                    if (_activeConversationId.value != openedId) return@launch
                    _activeConversation.value = conversation.copy(
                        otherKyberFingerprint = cached.kyberFingerprint,
                        keyChangedWarning = cached.keyChangedWarning
                    )
                    if (cached.keyChangedWarning) {
                        _peerKeyWarning.value =
                            "Peer key changed. Verify ${cached.kyberFingerprint} before trusting new messages."
                    } else {
                        _peerKeyWarning.value = null
                    }
                }
            }
        }
    }

    fun openConversationById(conversationId: String) {
        viewModelScope.launch {
            val existing = conversations.value.find { it.id == conversationId }
            if (existing != null) {
                openConversation(existing)
                return@launch
            }
            if (com.example.data.cloud.ConversationIds.isGroupId(conversationId)) {
                val remote = runCatching { chatRepository.getConversation(conversationId) }.getOrNull()
                if (remote != null) {
                    openConversation(remote)
                    return@launch
                }
            }
            _activeConversationId.value = conversationId
            ActiveChatTracker.setActiveConversation(conversationId)
            _activeConversation.value = CloudConversation(
                id = conversationId,
                otherUid = "",
                otherUsername = "chat",
                otherAvatarId = 0,
                lastMessageText = "",
                lastMessageAt = 0L
            )
        }
    }

    fun closeChat() {
        _overlay.value = Overlay.NONE
        _activeConversationId.value = null
        _activeConversation.value = null
        ActiveChatTracker.setActiveConversation(null)
        _peerKeyWarning.value = null
        _transportHint.value = null
    }

    fun acknowledgePeerKeyChange() {
        val active = _activeConversation.value ?: return
        if (active.isGroup) {
            val uids = pendingGroupKeyChanges.keys
            viewModelScope.launch {
                uids.forEach { repository.clearPeerKeyWarning(it) }
                pendingGroupKeyChanges = emptyMap()
                _peerKeyWarning.value = null
                _chatError.value = null
            }
            return
        }
        val uid = active.otherUid
        viewModelScope.launch {
            repository.clearPeerKeyWarning(uid)
            _peerKeyWarning.value = null
            _activeConversation.value = _activeConversation.value?.copy(keyChangedWarning = false)
        }
    }

    fun markActiveChatSeen() {
        val conversationId = _activeConversationId.value ?: return
        val myUid = firebaseUser.value?.uid ?: return
        hybrid.markMessagesSeen(conversationId, myUid, activeMessages.value)
    }

    fun sendMessage(content: String) {
        val conversation = _activeConversation.value ?: return
        sendTo(conversation, content)
    }

    /**
     * Sends a photo: it is shrunk, stripped of metadata and encrypted with a fresh AES-256 key;
     * the ciphertext goes to Firestore and the key travels inside the normal E2EE message.
     */
    fun sendImage(uri: android.net.Uri, caption: String) {
        val conversation = _activeConversation.value ?: return
        if (!com.example.data.NetworkConnectivity.isOnline(getApplication())) {
            _chatError.value = "Photos need an internet connection."
            return
        }
        viewModelScope.launch {
            _imageSending.value = true
            try {
                val text = imageAttachments.prepareAndUpload(uri, conversation.id, caption)
                // Send to the chat the photo was picked in, even if the user navigated away.
                sendTo(_activeConversation.value?.takeIf { it.id == conversation.id } ?: conversation, text)
            } catch (e: Exception) {
                if (_activeConversationId.value == conversation.id) {
                    _chatError.value = friendlyError(e, "Couldn't send the photo.")
                }
            } finally {
                _imageSending.value = false
            }
        }
    }

    suspend fun loadImage(
        conversationId: String,
        ref: com.example.crypto.AttachmentCrypto.ImageRef,
        maxDim: Int = 1080
    ): android.graphics.Bitmap? = imageAttachments.load(conversationId, ref, maxDim)

    private fun sendTo(conversation: CloudConversation, content: String) {
        val conversationId = conversation.id
        val recipientUid = conversation.otherUid
        val myUid = firebaseUser.value?.uid ?: return
        if (content.isBlank()) return
        if (conversation.isGroup) {
            sendGroupMessage(conversation, myUid, content.trim())
            return
        }
        if (recipientUid.isBlank()) {
            _chatError.value = "Missing recipient."
            return
        }
        viewModelScope.launch {
            val isOnline = com.example.data.NetworkConnectivity.isOnline(getApplication())
            val cachedEntry = runCatching { repository.getCachedPeerKey(recipientUid) }.getOrNull()

            // Block send if the peer's key changed and the user hasn't verified the new fingerprint.
            if (cachedEntry?.keyChangedWarning == true) {
                if (_activeConversationId.value == conversationId) {
                    _peerKeyWarning.value =
                        "Security key changed — verify ${cachedEntry.kyberFingerprint} before sending."
                    _chatError.value = "Verify the new security key above before sending."
                }
                return@launch
            }

            // Refresh from Firestore if online and cache is blank or older than 5 minutes.
            val cacheStale = cachedEntry == null ||
                (System.currentTimeMillis() - cachedEntry.lastVerifiedAt > 5 * 60 * 1000L)
            var peerKey = cachedEntry?.kyberPublicKey
            if (isOnline && (peerKey.isNullOrBlank() || cacheStale)) {
                val remote = runCatching { userDirectory.getUser(recipientUid) }.getOrNull()
                if (remote != null && remote.kyberPublicKey.isNotBlank()) {
                    val updated = repository.cachePeerKey(
                        remote.uid,
                        remote.username,
                        remote.kyberPublicKey,
                        remote.kyberFingerprint,
                        remote.kemAlg
                    )
                    // Key changed between cache and now — block and surface the warning.
                    if (updated.keyChangedWarning && _activeConversationId.value == conversationId) {
                        _peerKeyWarning.value =
                            "Peer key changed. Verify ${updated.kyberFingerprint} before trusting new messages."
                        _chatError.value = "Verify the new security key above before sending."
                        return@launch
                    }
                    peerKey = remote.kyberPublicKey
                }
            }
            if (peerKey.isNullOrBlank() || !KyberEngine.isRealMlKemPublicKey(peerKey)) {
                if (_activeConversationId.value == conversationId) {
                    _chatError.value = if (com.example.data.NetworkConnectivity.isOnline(getApplication())) {
                        "Recipient has no ML-KEM public key yet. They must open the app online once."
                    } else {
                        "Offline and no saved key for this chat. Open this chat once online, then you can message offline."
                    }
                }
                return@launch
            }

            val result = hybrid.sendSecureMessage(
                conversationId = conversationId,
                recipientUid = recipientUid,
                recipientPublicKey = peerKey,
                plaintext = content.trim(),
                senderUid = myUid,
                otherUsername = conversation.otherUsername,
                otherAvatarId = conversation.otherAvatarId,
                otherFingerprint = conversation.otherKyberFingerprint
            )
            // Only update UI hints if user is still in this chat.
            if (_activeConversationId.value != conversationId) return@launch
            result.onSuccess { envelope ->
                _transportHint.value = when {
                    envelope.transport == "BLE" -> "Sending via Bluetooth mesh…"
                    !com.example.data.NetworkConnectivity.isOnline(getApplication()) ->
                        "Saved offline — will send when internet returns"
                    else -> "Sent encrypted (ML-KEM + AES-GCM)"
                }
                _chatError.value = null
            }.onFailure { error ->
                _chatError.value = error.message ?: "Failed to send message."
            }
        }
    }

    // ---------------- Groups ----------------

    fun openNewGroup() {
        searchQuery.value = ""
        _userSearchResults.value = emptyList()
        _groupError.value = null
        _overlay.value = Overlay.NEW_GROUP
    }

    fun openGroupInfo() {
        if (_activeConversation.value?.isGroup != true) return
        searchQuery.value = ""
        _userSearchResults.value = emptyList()
        _groupError.value = null
        _overlay.value = Overlay.GROUP_INFO
    }

    fun closeOverlay() {
        searchQuery.value = ""
        _userSearchResults.value = emptyList()
        _groupError.value = null
        _overlay.value = Overlay.NONE
    }

    fun createGroup(name: String, members: List<CloudUser>) {
        if (_groupBusy.value) return
        viewModelScope.launch {
            _groupBusy.value = true
            _groupError.value = null
            try {
                val me = _cloudProfile.value ?: userDirectory.getCurrentUserProfile()
                if (me == null) {
                    _groupError.value = "Set up your username first."
                    return@launch
                }
                val missingKeys = members.filter { !KyberEngine.isRealMlKemPublicKey(it.kyberPublicKey) }
                if (missingKeys.isNotEmpty()) {
                    _groupError.value = missingKeys.joinToString(prefix = "Can't add ", postfix = " yet — they need to open QuantumMesh once to create encryption keys.") { "@" + it.username }
                    return@launch
                }
                chatRepository.createGroup(me, members, name)
                    .onSuccess { group ->
                        members.forEach { m ->
                            runCatching {
                                repository.cachePeerKey(m.uid, m.username, m.kyberPublicKey, m.kyberFingerprint, m.kemAlg)
                            }
                        }
                        runCatching { hybrid.cacheConversation(group) }
                        _overlay.value = Overlay.NONE
                        searchQuery.value = ""
                        _userSearchResults.value = emptyList()
                        openConversation(group)
                    }
                    .onFailure { _groupError.value = friendlyError(it, "Could not create the group.") }
            } finally {
                _groupBusy.value = false
            }
        }
    }

    fun addGroupMembers(users: List<CloudUser>) {
        val group = _activeConversation.value?.takeIf { it.isGroup } ?: return
        viewModelScope.launch {
            _groupBusy.value = true
            _groupError.value = null
            val missingKeys = users.filter { !KyberEngine.isRealMlKemPublicKey(it.kyberPublicKey) }
            if (missingKeys.isNotEmpty()) {
                _groupError.value = missingKeys.joinToString(prefix = "Can't add ", postfix = " yet — no encryption key.") { "@" + it.username }
                _groupBusy.value = false
                return@launch
            }
            chatRepository.addGroupMembers(group.id, users)
                .onSuccess {
                    users.forEach { u ->
                        runCatching { repository.cachePeerKey(u.uid, u.username, u.kyberPublicKey, u.kyberFingerprint, u.kemAlg) }
                    }
                    refreshActiveGroup()
                    searchQuery.value = ""
                    _userSearchResults.value = emptyList()
                    flashStatus("Added ${users.size} member${if (users.size == 1) "" else "s"}")
                }
                .onFailure { _groupError.value = friendlyError(it, "Could not add members.") }
            _groupBusy.value = false
        }
    }

    fun removeGroupMember(uid: String) {
        val group = _activeConversation.value?.takeIf { it.isGroup } ?: return
        viewModelScope.launch {
            _groupBusy.value = true
            _groupError.value = null
            chatRepository.removeGroupMember(group.id, uid)
                .onSuccess { refreshActiveGroup() }
                .onFailure { _groupError.value = friendlyError(it, "Could not remove member.") }
            _groupBusy.value = false
        }
    }

    fun renameGroup(name: String) {
        val group = _activeConversation.value?.takeIf { it.isGroup } ?: return
        viewModelScope.launch {
            _groupBusy.value = true
            _groupError.value = null
            chatRepository.renameGroup(group.id, name)
                .onSuccess { refreshActiveGroup() }
                .onFailure { _groupError.value = friendlyError(it, "Could not rename the group.") }
            _groupBusy.value = false
        }
    }

    fun leaveActiveGroup() {
        val group = _activeConversation.value?.takeIf { it.isGroup } ?: return
        viewModelScope.launch {
            _groupBusy.value = true
            _groupError.value = null
            chatRepository.leaveGroup(group.id)
                .onSuccess {
                    runCatching { hybrid.forgetConversation(group.id) }
                    closeChat()
                    flashStatus("You left ${group.groupName}")
                }
                .onFailure { _groupError.value = friendlyError(it, "Could not leave the group.") }
            _groupBusy.value = false
        }
    }

    private suspend fun refreshActiveGroup() {
        val id = _activeConversationId.value ?: return
        val fresh = runCatching { chatRepository.getConversation(id) }.getOrNull() ?: return
        if (_activeConversationId.value == id) {
            _activeConversation.value = fresh
            runCatching { hybrid.cacheConversation(fresh) }
        }
    }

    private fun friendlyError(error: Throwable, fallback: String): String {
        val msg = error.message.orEmpty()
        return when {
            msg.contains("PERMISSION_DENIED", ignoreCase = true) -> "$fallback (not allowed)"
            msg.contains("UNAVAILABLE", ignoreCase = true) -> "$fallback You're offline."
            msg.isNotBlank() && msg.length < 140 -> msg
            else -> fallback
        }
    }

    private fun sendGroupMessage(conversation: CloudConversation, myUid: String, text: String) {
        val conversationId = conversation.id
        viewModelScope.launch {
            val online = com.example.data.NetworkConnectivity.isOnline(getApplication())
            val myKey = userProfile.value?.kyberPublicKey ?: db.messengerDao().getUserProfile()?.kyberPublicKey
            if (myKey.isNullOrBlank()) {
                _chatError.value = "Your encryption key isn't ready yet."
                return@launch
            }
            // Use the freshest member list when online.
            val group = if (online) {
                runCatching { chatRepository.getConversation(conversationId) }.getOrNull() ?: conversation
            } else conversation
            if (myUid !in group.members) {
                _chatError.value = "You're no longer a member of this group."
                return@launch
            }
            val keys = linkedMapOf(myUid to myKey)
            val missing = mutableListOf<String>()
            val changed = linkedMapOf<String, String>()
            for (member in group.members.values) {
                if (member.uid == myUid) continue
                var cached = runCatching { repository.getCachedPeerKey(member.uid) }.getOrNull()
                val stale = cached == null || System.currentTimeMillis() - cached.lastVerifiedAt > 5 * 60 * 1000L
                if (online && stale) {
                    val remote = runCatching { userDirectory.getUser(member.uid) }.getOrNull()
                    if (remote != null && remote.kyberPublicKey.isNotBlank()) {
                        cached = repository.cachePeerKey(
                            remote.uid, remote.username, remote.kyberPublicKey, remote.kyberFingerprint, remote.kemAlg
                        )
                    }
                }
                when {
                    cached == null || !KyberEngine.isRealMlKemPublicKey(cached.kyberPublicKey) -> missing += member.username
                    cached.keyChangedWarning -> changed[member.uid] = member.username
                    else -> keys[member.uid] = cached.kyberPublicKey
                }
            }
            if (_activeConversationId.value != conversationId) return@launch
            if (changed.isNotEmpty()) {
                pendingGroupKeyChanges = changed
                _peerKeyWarning.value = changed.values.joinToString(
                    prefix = "Security key changed for ",
                    postfix = ". Tap to accept the new key."
                ) { "@$it" }
                _chatError.value = "Verify the changed security key before sending."
                return@launch
            }
            if (missing.isNotEmpty()) {
                _chatError.value = if (online) {
                    missing.joinToString(prefix = "No encryption key yet for ", postfix = ".") { "@$it" }
                } else {
                    "Offline and some members' keys aren't saved yet. Open this group once online."
                }
                return@launch
            }
            if (_activeConversation.value?.members != group.members) {
                _activeConversation.value = group
            }
            hybrid.sendGroupMessage(group, keys, text, myUid)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        _chatError.value = null
                        _transportHint.value = if (online) {
                            "Sent encrypted to ${keys.size - 1} member${if (keys.size == 2) "" else "s"}"
                        } else {
                            "Saved offline — will send when internet returns"
                        }
                    }
                }
                .onFailure { error ->
                    if (_activeConversationId.value == conversationId) {
                        _chatError.value = friendlyError(error, "Failed to send message.")
                    }
                }
        }
    }

    fun setMeshRelayEnabled(enabled: Boolean) {
        _meshEnabled.value = enabled
        hybrid.setMeshEnabled(enabled)
        _statusMessage.value = if (enabled) {
            "Experimental Bluetooth mesh ON — background BLE may use more battery"
        } else {
            "Bluetooth mesh OFF — Firebase only (recommended)"
        }
        viewModelScope.launch {
            delay(3000)
            if (_statusMessage.value?.contains("Bluetooth mesh") == true) {
                _statusMessage.value = null
            }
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

    fun updateProfileName(newName: String) {
        viewModelScope.launch {
            val avatar = userProfile.value?.avatarId ?: setupAvatarSelected.value
            val currentUsername = userProfile.value?.username.orEmpty()
            if (currentUsername.isBlank()) return@launch
            val keys = repository.ensureMlKemKeys()
            val claim = userDirectory.claimUsername(
                rawUsername = currentUsername,
                displayName = newName.ifBlank { currentUsername },
                avatarId = avatar,
                kyberPublicKey = keys?.kyberPublicKey.orEmpty(),
                kyberFingerprint = keys?.kyberPublicKey?.let { KyberEngine.computeFingerprint(it) }.orEmpty()
            )
            claim.onSuccess { cloud ->
                _cloudProfile.value = cloud
                repository.completeProfileSetup(cloud.username, cloud.displayName, cloud.avatarId)
            }
        }
    }

    fun computeKyberFingerprint(pubKey: String): String {
        return KyberEngine.computeFingerprint(pubKey)
    }

    fun getSecurityState(entropyBalance: Int): QrngSecurityState {
        return repository.evaluateSecurityState(entropyBalance)
    }
}
