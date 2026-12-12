package com.example

import android.app.Application
import com.example.crypto.KyberEngine
import com.example.data.db.AppDatabase
import com.example.mesh.MeshNetworkManager
import com.example.notifications.IncomingMessageWatcher
import com.example.notifications.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class QuantumMeshApp : Application() {
    private val appJob = SupervisorJob()
    val appScope = CoroutineScope(Dispatchers.IO + appJob)

    lateinit var incomingMessageWatcher: IncomingMessageWatcher
        private set

    lateinit var meshNetworkManager: MeshNetworkManager
        private set

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        if (auth.currentUser != null) {
            incomingMessageWatcher.start()
        } else {
            incomingMessageWatcher.stop()
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        NotificationHelper.ensureChannels(this)
        val dao = AppDatabase.getDatabase(this).messengerDao()
        meshNetworkManager = MeshNetworkManager(dao, appScope)
        meshNetworkManager.bind(
            context = this,
            myUid = { Firebase.auth.currentUser?.uid },
            myPrivateKey = {
                // Blocking read on IO scope callers; Room suspend can't block here synchronously.
                // Private key is supplied again from ViewModel bind; this is a best-effort cache.
                null
            },
            myFingerprint = { null }
        )
        // Refresh key providers once DB is ready
        appScope.launch {
            val profile = dao.getUserProfile()
            meshNetworkManager.bind(
                context = this@QuantumMeshApp,
                myUid = { Firebase.auth.currentUser?.uid },
                myPrivateKey = {
                    // Re-read each time from DB via cached profile updates from ViewModel
                    cachedPrivateKey
                },
                myFingerprint = {
                    cachedPublicKey?.let { KyberEngine.computeFingerprint(it) }
                }
            )
            if (profile != null) {
                cachedPrivateKey = profile.kyberPrivateKey
                cachedPublicKey = profile.kyberPublicKey
            }
        }

        incomingMessageWatcher = IncomingMessageWatcher(applicationContext)
        Firebase.auth.addAuthStateListener(authStateListener)
        if (Firebase.auth.currentUser != null) {
            incomingMessageWatcher.start()
        }
    }

    fun updateLocalKeys(publicKey: String, privateKey: String) {
        cachedPublicKey = publicKey
        cachedPrivateKey = privateKey
    }

    companion object {
        lateinit var instance: QuantumMeshApp
            private set

        @Volatile
        var cachedPrivateKey: String? = null

        @Volatile
        var cachedPublicKey: String? = null
    }
}
