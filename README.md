# QuantumMesh

### A Hybrid End-to-End Encrypted Android Messenger with Post-Quantum Cryptography and Experimental Bluetooth Mesh Networking

QuantumMesh is an Android messaging application designed to support secure communication through two transport modes: Firebase-powered cloud messaging when internet connectivity is available, and experimental Bluetooth Low Energy (BLE) store-and-forward messaging when devices are offline.

The application uses **ML-KEM-512** for post-quantum key encapsulation and **AES-256-GCM** for authenticated message encryption. It also supports optional entropy from the Australian National University's Quantum Random Number Generator (ANU QRNG).

---
## 🎥 Project Demo

[▶ Watch QuantumMesh Demo](demo/QuantumMesh-Demo.mp4)
## Overview

Traditional messaging applications generally depend on an internet connection and centralized communication infrastructure. QuantumMesh explores an alternative hybrid architecture that combines cloud connectivity with nearby-device communication.

Its main objectives are:

- Protect message contents through end-to-end encryption.
- Explore post-quantum cryptographic key establishment.
- Support cloud-based communication through Firebase.
- Experiment with offline message relay using Bluetooth Low Energy.
- Maintain local message data and pending messages on the device.
- Provide message delivery states and push notifications.

## Key Features

### 1. Post-Quantum Cryptography

- ML-KEM-512 key generation and key encapsulation using Bouncy Castle.
- AES-256-GCM authenticated encryption for message contents.
- HKDF-based derivation of symmetric encryption keys.
- SHA-256-based public-key fingerprints.
- Optional ANU QRNG entropy integration.
- Local storage of private keys.

### 2. Hybrid Messaging

**Online mode — Firebase**

- Firebase Authentication using email and password.
- Cloud Firestore for encrypted message envelopes.
- User directory and username-based discovery.
- Message synchronization between devices.
- Firebase Cloud Messaging (FCM) notifications.

**Offline mode — Bluetooth Mesh (Experimental)**

- Bluetooth Low Energy advertising and scanning.
- GATT-based communication between nearby devices.
- Store-and-forward message relay.
- Time-to-live (TTL) and hop-count handling.
- Duplicate-message detection using previously seen message IDs.
- Pending message queue and cloud synchronization when connectivity returns.

> **Note:** BLE mesh is experimental and disabled by default. Its reliability depends on Android permissions, device compatibility, background execution restrictions and real-world testing.

### 3. Local Data Management

- Room Database for local persistence.
- Local conversation and message caching.
- Private-key and peer-key storage.
- BLE outbox and seen-message tracking.
- Local entropy reserve management.

### 4. User Experience

- Modern Android interface built with Jetpack Compose.
- Email/password authentication and onboarding.
- Username-based user discovery.
- One-to-one conversations.
- Message delivery indicators: Sending, Sent, Delivered and Seen.
- Security settings and public-key fingerprint information.
- QRNG reserve status and refresh controls.
- Experimental BLE mesh toggle.

---

## Technology Stack

| Category | Technologies |
|---|---|
| Platform | Android |
| Programming Language | Kotlin |
| UI Framework | Jetpack Compose |
| Cryptography | ML-KEM-512, AES-256-GCM, HKDF, SHA-256 |
| Cryptographic Library | Bouncy Castle |
| Cloud Backend | Firebase |
| Authentication | Firebase Authentication |
| Database | Cloud Firestore |
| Local Storage | Room Database |
| Notifications | Firebase Cloud Messaging |
| Offline Communication | Bluetooth Low Energy (BLE), GATT |
| Quantum Entropy | ANU Quantum Random Number Generator API |
| Background Processing | Android Foreground Service |
| Build System | Gradle, Kotlin DSL |
| Cloud Functions | Node.js, Firebase Cloud Functions |

---

## System Architecture

QuantumMesh follows a layered architecture that separates the user interface, application logic, cryptography, local persistence and communication transports.

```mermaid
flowchart TD
    A[Jetpack Compose UI] --> B[MessengerViewModel]
    B --> C[Hybrid Messaging Controller]

    C --> D[Cryptography Engine]
    D --> E[ML-KEM-512]
    D --> F[HKDF + AES-256-GCM]
    D --> G[Optional ANU QRNG]

    C --> H[Room Database]
    C --> I{Connectivity and Mesh State}

    I -->|Internet Available| J[Firebase]
    J --> K[Cloud Firestore]
    J --> L[Firebase Authentication]
    J --> M[Firebase Cloud Messaging]

    I -->|Offline + Mesh Enabled| N[BLE Mesh Manager]
    N --> O[BLE GATT Transport]
    O --> P[Nearby Android Devices]

    H --> Q[Local Cache and Pending Outbox]
```

### Message Encryption Flow

1. The recipient has an ML-KEM-512 public/private key pair.
2. The sender obtains the recipient's public key.
3. The sender encapsulates a shared secret using the recipient's public key.
4. HKDF derives symmetric key material from the shared secret, with optional QRNG entropy incorporated as salt.
5. AES-256-GCM encrypts the message using a unique nonce.
6. The encrypted message envelope is sent through the selected transport.
7. The recipient uses their private key to decapsulate the shared secret.
8. The recipient derives the corresponding AES key and verifies/decrypts the message.

The encrypted message envelope contains information such as the KEM ciphertext, nonce, encrypted message, sender and recipient identifiers, algorithm metadata and transport information.

**Important:** ML-KEM is a key-encapsulation mechanism, not a digital signature scheme. Public-key identity verification is a separate security requirement. QuantumMesh currently uses a trust-on-first-use (TOFU) peer-key cache and fingerprint-change warnings; users should not assume this is equivalent to independently verified identity authentication.

---

## Project Structure

```text
Quantummessage/
│
├── app/
│   ├── src/main/
│   │   ├── java/com/example/
│   │   │   ├── crypto/
│   │   │   │   ├── KyberEngine.kt
│   │   │   │   └── QrngEngine.kt
│   │   │   │
│   │   │   ├── data/
│   │   │   │   ├── HybridMessagingController.kt
│   │   │   │   ├── MessengerRepository.kt
│   │   │   │   ├── FirebaseAuthRepository.kt
│   │   │   │   ├── NetworkConnectivity.kt
│   │   │   │   ├── cloud/
│   │   │   │   └── db/
│   │   │   │
│   │   │   ├── mesh/
│   │   │   │   ├── BleMeshTransport.kt
│   │   │   │   ├── MeshNetworkManager.kt
│   │   │   │   ├── MeshPacket.kt
│   │   │   │   └── MeshRelayService.kt
│   │   │   │
│   │   │   ├── notifications/
│   │   │   ├── security/
│   │   │   ├── ui/
│   │   │   ├── MainActivity.kt
│   │   │   └── QuantumMeshApp.kt
│   │   │
│   │   └── AndroidManifest.xml
│   │
│   └── build.gradle.kts
│
├── functions/
│   ├── index.js
│   └── package.json
│
├── docs/
│   ├── architecture-diagram.html
│   └── quantummesh-architecture.png
│
├── assets/
├── demo/
├── firestore.rules
├── firestore.indexes.json
├── firebase.json
├── ARCHITECTURE.md
├── ROADMAP.md
├── gradle/
├── build.gradle.kts
└── settings.gradle.kts
```

---

## Getting Started

### Prerequisites

Install the following tools:

- Android Studio.
- Android SDK compatible with the project's compile SDK configuration.
- JDK compatible with the Gradle build.
- Git.
- A Firebase project with the required Android application registered.
- Two compatible Android devices for testing BLE communication.

### 1. Clone the Repository

```bash
git clone https://github.com/madhavchaturvedi005/Quantummessage.git
cd Quantummessage
```

### 2. Configure Firebase

1. Create or select a Firebase project.
2. Register an Android application using the application ID:

   `com.aistudio.quantummesh.qvzkpt`

3. Download the corresponding `google-services.json`.
4. Place it inside the `app/` directory.
5. Enable Email/Password authentication.
6. Create a Cloud Firestore database.
7. Deploy the repository's Firestore rules and indexes.

### 3. Build the Android Application

Open the project in Android Studio and allow Gradle to synchronize.

Alternatively, use the Gradle wrapper:

```bash
# Windows
gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

### 4. Deploy Firebase Cloud Functions

Install Node.js 22 and Firebase CLI, authenticate with Firebase, then run:

```bash
cd functions
npm install
cd ..
firebase deploy --only functions
```

Deploy Firestore rules and indexes separately:

```bash
firebase deploy --only firestore:rules,firestore:indexes
```

Make sure the Firebase CLI is targeting your own configured project before deployment.

---

## Security Considerations

QuantumMesh is an experimental secure-messaging project. Its use of modern cryptographic algorithms does not by itself establish that the complete application is production-secure.

Important considerations include:

- Private keys should remain protected on the user's device.
- Message contents should be encrypted before transmission.
- AES-GCM nonces must never be reused with the same encryption key.
- Authentication and authorization must be enforced independently of encryption.
- Public-key fingerprints should be verified through a trusted channel for stronger identity assurance.
- Firestore security rules should restrict access to authorized conversation participants.
- QRNG entropy is optional; the application also supports classical cryptographic randomness.
- BLE relays should forward encrypted message envelopes rather than plaintext.
- Device compromise, metadata exposure, key loss, replay attacks and insecure backups remain relevant threat considerations.

For technical details, refer to [ARCHITECTURE.md](ARCHITECTURE.md).

---

## Current Limitations and Future Improvements

The project includes working cloud messaging and an experimental BLE mesh implementation. Further engineering and security validation are needed before treating it as a production-grade secure messenger.

Potential improvements include:

- Stronger contact identity verification using QR codes or safety numbers.
- More extensive BLE multi-device and long-duration testing.
- Improved message pagination and synchronization at scale.
- Robust Room database migration strategies.
- Forward-secrecy mechanisms and improved key lifecycle management.
- Post-quantum digital signatures for identity authentication.
- Further security testing, including replay and key-substitution scenarios.

---

## Documentation

Additional technical documentation is available in the repository:

- [System Architecture](ARCHITECTURE.md)
- [Feature Roadmap](ROADMAP.md)
- [Project Report](QuantumMesh_Project_Report.pdf)
- [Architecture Diagram](docs/quantummesh-architecture.png)

---

## Project Information

**Project:** QuantumMesh  
**Platform:** Android  
**Domain:** Secure Communication, Post-Quantum Cryptography, Mobile Networking  
**Project Type:** Collaborative Academic / Engineering Project

**Repository:** https://github.com/madhavchaturvedi005/Quantummessage

---

## Disclaimer

QuantumMesh is an educational and experimental software project. It is not independently audited or certified for handling highly sensitive communications. Cryptographic algorithm selection alone does not guarantee end-to-end security; implementation, key management, identity verification, device security and operational configuration are equally important.

