# QuantumMesh — Product Architecture

**Document type:** Final system architecture reference  
**Product:** QuantumMesh (Quantum Message)  
**Platform:** Android (Jetpack Compose) + Firebase backend  
**Firebase project:** `quantum-7b060`  
**Android applicationId:** `com.aistudio.quantummesh.qvzkpt`  
**Kotlin package:** `com.example`  
**Last aligned to codebase:** Room DB v4, hybrid ML-KEM + BLE mesh messaging (full field-level inventory)

This document is the canonical architecture description for the entire product: client, local storage, crypto, cloud, mesh, notifications, security, permissions, DAO APIs, UI copy, prefs, and production vs device-local behaviour. Diagrams use **Mermaid** so they render in GitHub, Notion, Confluence, Google Docs (via Mermaid plugins / export tools), and Markdown-to-DOCX/PDF pipelines.

---

## Table of contents

1. [Executive summary](#1-executive-summary)
2. [System context](#2-system-context)
3. [High-level architecture](#3-high-level-architecture)
4. [Repository & module layout](#4-repository--module-layout)
5. [Application lifecycle & navigation](#5-application-lifecycle--navigation)
6. [Authentication & onboarding](#6-authentication--onboarding)
7. [Cryptography (E2EE)](#7-cryptography-e2ee)
8. [Quantum RNG (ANU) integration](#8-quantum-rng-anu-integration)
9. [Cloud / Firebase data model](#9-cloud--firebase-data-model)
10. [Local Room database](#10-local-room-database)
11. [Hybrid messaging controller](#11-hybrid-messaging-controller)
12. [Online (production cloud) message path](#12-online-production-cloud-message-path)
13. [Offline BLE mesh path](#13-offline-ble-mesh-path)
14. [Cloud ↔ mesh sync](#14-cloud--mesh-sync)
15. [Notifications](#15-notifications)
16. [UI layer & ViewModel](#16-ui-layer--viewmodel)
17. [Network connectivity policy](#17-network-connectivity-policy)
18. [Security model & threat notes](#18-security-model--threat-notes)
19. [Firestore security rules](#19-firestore-security-rules)
20. [Cloud Functions](#20-cloud-functions)
21. [Background services & battery](#21-background-services--battery)
22. [Build, dependencies & configuration](#22-build-dependencies--configuration)
23. [Local vs production behaviour matrix](#23-local-vs-production-behaviour-matrix)
24. [Sequence diagrams (end-to-end)](#24-sequence-diagrams-end-to-end)
25. [Known gaps & technical debt](#25-known-gaps--technical-debt)
26. [Glossary](#26-glossary)
27. [AndroidManifest & runtime permissions](#27-androidmanifest--runtime-permissions)
28. [QuantumMeshApp init order & key caches](#28-quantummeshapp-init-order--key-caches)
29. [SharedPreferences inventory](#29-sharedpreferences-inventory)
30. [MessengerDao API catalog](#30-messengerdao-api-catalog)
31. [Room column-level schemas](#31-room-column-level-schemas)
32. [Firestore write maps (exact fields)](#32-firestore-write-maps-exact-fields)
33. [ViewModel state, enums & user-facing strings](#33-viewmodel-state-enums--user-facing-strings)
34. [UI screen inventory (sections & copy)](#34-ui-screen-inventory-sections--copy)
35. [Repository method reference](#35-repository-method-reference)
36. [BLE constants, GATT & mesh status events](#36-ble-constants-gatt--mesh-status-events)
37. [Operational runbooks](#37-operational-runbooks)
38. [Testing & quality tooling](#38-testing--quality-tooling)
39. [Data flow cheat sheets](#39-data-flow-cheat-sheets)

---

## 1. Executive summary

QuantumMesh is a **hybrid end-to-end encrypted (E2EE) 1:1 messenger**:

| Mode | Transport | When |
|------|-----------|------|
| **Cloud** | Firebase Auth + Cloud Firestore | Device has validated internet |
| **Mesh** | Bluetooth Low Energy (BLE) store-and-forward | Offline / no validated internet, mesh enabled |

**Encryption (both transports):**

- **KEM:** ML-KEM-512 (Kyber) via Bouncy Castle PQC  
- **AEAD:** AES-256-GCM  
- **Optional entropy salt:** ANU Quantum Random Number Generator (QRNG) bytes mixed into HKDF  
- **Plaintext never stored in Firestore** for the encrypted path (only ciphertext envelopes)

**Local device responsibilities:**

- Hold the user’s **private** ML-KEM key (Room)  
- Cache plaintext for UI offline  
- Cache peer public keys (TOFU)  
- Queue BLE outbox / seen IDs  
- Merge cloud + local conversation lists  

**Cloud responsibilities:**

- Identity (email/password Auth)  
- Public user directory (username + public key)  
- Encrypted message envelopes + conversation metadata  
- FCM token storage + push trigger (Cloud Function)  

---

## 2. System context

```mermaid
C4Context
title QuantumMesh — System Context

Person(userA, "User A", "Android device")
Person(userB, "User B", "Android device")

System(app, "QuantumMesh App", "Compose client: E2EE, Room, BLE mesh")
System_Ext(firebase, "Firebase", "Auth, Firestore, FCM, Cloud Functions")
System_Ext(anu, "ANU QRNG API", "https://qrng.anu.edu.au")
System_Ext(ble, "BLE Radio / Nearby Phones", "GATT advertise, scan, write")

Rel(userA, app, "Uses")
Rel(userB, app, "Uses")
Rel(app, firebase, "Auth, sync envelopes, directory, push tokens")
Rel(app, anu, "Fetch quantum entropy when online")
Rel(app, ble, "Relay encrypted packets when offline")
Rel(firebase, userA, "FCM push (when app killed / background)")
Rel(firebase, userB, "FCM push")
```

If your Doc exporter does not support C4, use this equivalent flowchart:

```mermaid
flowchart LR
  subgraph Devices
    UA[User A Android]
    UB[User B Android]
  end

  subgraph QuantumMesh_Client
    APP[QuantumMesh App<br/>Compose + Room + Crypto + BLE]
  end

  subgraph Production_Cloud
    FA[Firebase Auth]
    FS[(Cloud Firestore)]
    FCM[Firebase Cloud Messaging]
    CF[Cloud Function<br/>notifyOnNewMessage]
  end

  ANU[ANU QRNG HTTPS API]
  MESH[Nearby BLE peers / relays]

  UA --> APP
  UB --> APP
  APP <--> FA
  APP <--> FS
  APP --> ANU
  APP <--> MESH
  FS --> CF --> FCM --> UA
  FCM --> UB
```

---

## 3. High-level architecture

```mermaid
flowchart TB
  subgraph Presentation
    UI[Compose Screens]
    VM[MessengerViewModel]
  end

  subgraph Domain_Controllers
    HYB[HybridMessagingController]
    MESH_MGR[MeshNetworkManager]
    AUTH_R[FirebaseAuthRepository]
    DIR[UserDirectoryRepository]
    CHAT[ChatRepository]
    MSG_R[MessengerRepository]
  end

  subgraph Crypto
    KYBER[KyberEngine<br/>ML-KEM-512 + AES-GCM]
    QRNG[QrngEngine<br/>ANU + Room reserve]
  end

  subgraph Local
    ROOM[(Room: quantum_mesh_db v4)]
    PREFS[SharedPreferences<br/>quantum_mesh_prefs]
  end

  subgraph Transport
    FS[(Firestore)]
    BLE[BleMeshTransport]
    FGS[MeshRelayService FGS]
    NOTIF[FCM + IncomingMessageWatcher]
  end

  UI --> VM
  VM --> HYB
  VM --> AUTH_R
  VM --> DIR
  VM --> CHAT
  VM --> MSG_R
  HYB --> KYBER
  HYB --> QRNG
  HYB --> CHAT
  HYB --> MESH_MGR
  HYB --> ROOM
  MESH_MGR --> BLE
  MESH_MGR --> ROOM
  FGS --> MESH_MGR
  MSG_R --> ROOM
  MSG_R --> QRNG
  CHAT --> FS
  DIR --> FS
  AUTH_R --> FA[Firebase Auth]
  NOTIF --> FS
```

### Layer responsibilities

| Layer | Responsibility |
|-------|----------------|
| **UI** | Onboarding, home, chat thread, settings; no crypto logic |
| **ViewModel** | Session routing, chat open/send, search, mesh toggle, QRNG refresh |
| **HybridMessagingController** | Choose CLOUD vs BLE, encrypt, cache, observe merged messages, flush outbox |
| **ChatRepository / UserDirectory** | Firestore I/O only |
| **KyberEngine / QrngEngine** | Pure crypto + entropy |
| **Mesh stack** | Packet framing, hop/TTL, GATT, FGS flush |
| **Room** | Private keys, plaintext cache, outbox, peer TOFU, conversations |

---

## 4. Repository & module layout

```
Quantummessage/
├── app/                          # Android application module (:app)
│   ├── google-services.json      # Firebase project binding (quantum-7b060)
│   └── src/main/java/com/example/
│       ├── QuantumMeshApp.kt     # Application: DB, mesh, watcher wiring
│       ├── MainActivity.kt       # Compose host, permissions, deep links
│       ├── crypto/
│       │   ├── KyberEngine.kt
│       │   └── QrngEngine.kt
│       ├── data/
│       │   ├── HybridMessagingController.kt
│       │   ├── MessengerRepository.kt
│       │   ├── FirebaseAuthRepository.kt
│       │   ├── NetworkConnectivity.kt
│       │   ├── cloud/
│       │   │   ├── ChatRepository.kt
│       │   │   ├── UserDirectoryRepository.kt
│       │   │   └── CloudModels.kt
│       │   └── db/               # Room entities + DAO + AppDatabase
│       ├── mesh/
│       │   ├── MeshPacket.kt
│       │   ├── MeshNetworkManager.kt
│       │   ├── BleMeshTransport.kt
│       │   └── MeshRelayService.kt
│       ├── notifications/
│       │   ├── QuantumMessagingService.kt
│       │   ├── IncomingMessageWatcher.kt
│       │   ├── ActiveChatTracker.kt
│       │   ├── NotificationHelper.kt
│       │   └── FcmTokenRepository.kt
│       └── ui/
│           ├── screens/          # Onboarding, Home, Chat, Settings
│           ├── viewmodel/
│           ├── components/
│           └── theme/
├── functions/                    # Cloud Functions (Node)
│   └── index.js                  # notifyOnNewMessage
├── firestore.rules
├── firestore.indexes.json
├── firebase.json
├── .firebaserc
└── ARCHITECTURE.md               # This document
```

**Gradle modules:** single Android module `:app` + separate Node `functions/` codebase.

---

## 5. Application lifecycle & navigation

### Startup wiring (`QuantumMeshApp`)

```mermaid
sequenceDiagram
  participant OS as Android OS
  participant App as QuantumMeshApp
  participant Room as Room DB
  participant Mesh as MeshNetworkManager
  participant Watch as IncomingMessageWatcher
  participant Auth as Firebase Auth

  OS->>App: onCreate()
  App->>Room: build quantum_mesh_db
  App->>Mesh: construct + bind(uid, privateKey, fingerprint)
  App->>Watch: construct
  App->>Auth: authState listener
  Auth-->>App: signed in
  App->>Watch: start(uid)
  Auth-->>App: signed out
  App->>Watch: stop()
```

### UI navigation (state machine — no NavHost)

```mermaid
stateDiagram-v2
  [*] --> Bootstrapping
  Bootstrapping --> Onboarding: isBootstrapping = false<br/>onboardingStep != COMPLETED
  Bootstrapping --> Main: onboardingStep = COMPLETED<br/>activeConversationId = null
  Bootstrapping --> Chat: onboardingStep = COMPLETED<br/>activeConversationId != null

  Onboarding --> Main: COMPLETED
  Main --> Chat: openConversation / startChat / notification deep link
  Chat --> Main: closeChat()

  state Onboarding {
    [*] --> SPLASH
    SPLASH --> VALUE_PROP_1
    VALUE_PROP_1 --> VALUE_PROP_2
    VALUE_PROP_2 --> VALUE_PROP_3
    VALUE_PROP_3 --> PERMISSIONS_BLUETOOTH
    PERMISSIONS_BLUETOOTH --> PERMISSIONS_LOCATION
    PERMISSIONS_LOCATION --> PERMISSIONS_NOTIFICATIONS
    PERMISSIONS_NOTIFICATIONS --> AUTH
    AUTH --> PROFILE_SETUP
    PROFILE_SETUP --> KEY_GENERATION
    KEY_GENERATION --> COMPLETED
  }

  state Main {
    [*] --> CHATS
    CHATS --> SETTINGS
    SETTINGS --> CHATS
  }
```

### Deep link from notification

1. `NotificationHelper` puts `EXTRA_CONVERSATION_ID` on `MainActivity` intent.  
2. `handleNotificationIntent` calls `openConversationById`.  
3. Extra is **removed** after handling so rotation/recreate does not re-open the wrong chat.

---

## 6. Authentication & onboarding

### Auth provider

- Firebase **Email / Password** only (`firebase.json` → `emailPassword: true`)
- Implemented by `FirebaseAuthRepository` (`signUp`, `signIn`, `signOut`, `authState` Flow)
- UI enforces minimum password length **6**

### Username claim (directory)

```mermaid
flowchart TD
  A[User enters username + avatar] --> B{Valid regex<br/>^[a-zA-Z0-9_]{3,20}$}
  B -->|no| Z[Show error]
  B -->|yes| C[Firestore transaction]
  C --> D[Create usernames/usernameLower]
  C --> E[Write users/uid with public key fields]
  D -->|collision| Z
  E --> F[Local Room user_profile<br/>isSetupComplete = true]
  F --> G[Prefetch ANU QRNG]
  G --> H[Home]
```

### Cloud user document fields (`users/{uid}`)

| Field | Notes |
|-------|--------|
| `email` | Must match Auth token email on create |
| `username` / `usernameLower` | Unique via `usernames/{usernameLower}` |
| `displayName` | ≤ 40 chars |
| `avatarId` | 0–4 |
| `kyberPublicKey` | Hex public key only |
| `kyberFingerprint` | `MLKEM512:XXXX:XXXX:XXXX` |
| `kemAlg` | `ML-KEM-512` |
| `createdAt` / `updatedAt` | Timestamps |

**Never uploaded:** `kyberPrivateKey`, plaintext messages, entropy reserve bytes.

---

## 7. Cryptography (E2EE)

### Algorithm stack

| Piece | Choice / constant |
|-------|-------------------|
| KEM | ML-KEM-512 (`MLKEMParameters.ml_kem_512`, Bouncy Castle `bcprov-jdk18on:1.79`) |
| AEAD | AES-256-GCM — cipher `"AES/GCM/NoPadding"`, `GCMParameterSpec(128, iv)` |
| IV | 12 random bytes (`SecureRandom`) |
| KDF | HKDF-SHA256 via `HKDFBytesGenerator` + `SHA256Digest` |
| HKDF info | `"quantummesh-msg-v1"` |
| HKDF salt param | `null` (salt not used at HKDF layer; optional QRNG bytes appended to IKM instead) |
| IKM | `kemSharedSecret` alone, or `kemSharedSecret ∥ qrngBytes` when salt present |
| Alg label | `KyberEngine.ALG = "ML-KEM-512+AES-256-GCM"` |
| Fingerprint | SHA-256 of public key bytes → `MLKEM512:XXXX:XXXX:XXXX` (first 12 hex chars of digest, grouped) |
| Message id | `"msg_" + UUID.randomUUID().toString().replace("-", "")` |
| Envelope defaults | `ttl=5`, `hopCount=0`, `transport="CLOUD"` |

**Public key decode rule:** if hex string has even length, decode as hex; else treat as UTF-8 (`hexToByteArrayOrUtf8`). Fingerprint hashes that decoded byte array.

**`isRealMlKemPublicKey`:** rejects blank and legacy fake prefix `kyber512_pub_`; must successfully decode as ML-KEM public key.

**Public API:** `generateKyberKeyPair()`, `computeFingerprint()`, `isRealMlKemPublicKey()`, `encryptMessage()`, `decryptMessage()`.

### Encrypt path

```mermaid
flowchart LR
  PT[Plaintext UTF-8] --> ENC
  PK[Recipient ML-KEM public key] --> KEM[ML-KEM encapsulate]
  KEM --> SS[Shared secret]
  KEM --> CTK[KEM ciphertext]
  QRNG[Optional 16B QRNG salt] --> IKM[IKM = SS ∥ salt]
  SS --> IKM
  IKM --> HKDF[HKDF-SHA256]
  HKDF --> KEY[32-byte AES key]
  KEY --> GCM[AES-256-GCM]
  PT --> GCM
  IV[Random 12B IV] --> GCM
  GCM --> CTX[Ciphertext + tag]
  CTK --> ENV[EncryptedMessageEnvelope]
  CTX --> ENV
  IV --> ENV
  QRNG --> ENV
```

### Decrypt path

```mermaid
flowchart LR
  ENV[Envelope] --> KEMD[ML-KEM decapsulate<br/>with private key]
  KEMD --> SS[Shared secret]
  ENV --> SALT[qrngSalt if present]
  SS --> IKM
  SALT --> IKM
  IKM --> HKDF --> KEY --> GCM[AES-GCM decrypt]
  ENV --> GCM
  GCM --> PT[Plaintext]
```

### Envelope fields (in-memory / wire / Firestore)

| Field | Purpose |
|-------|---------|
| `messageId` | UUID / unique id |
| `alg` | Algorithm label |
| `senderUid` / `recipientUid` | Routing + access control |
| `kemCiphertextHex` | ML-KEM encapsulation |
| `ivHex` | GCM IV |
| `ciphertextHex` | AEAD ciphertext |
| `fingerprint` | Recipient public-key fingerprint at encrypt time |
| `createdAt` | Client timestamp (Firestore also uses server `createdAt`) |
| `qrngSaltHex` / `qrngUsed` | QRNG salt presence |
| `ttl` / `hopCount` | Mesh hop budget (default ttl = 5) |
| `transport` | `CLOUD` or `BLE` |

### TOFU peer keys (`peer_keys` table)

1. First time a peer’s public key is seen → cache + fingerprint.  
2. If later key differs → `keyChangedWarning = true` → UI warning.  
3. User can acknowledge (`acknowledgePeerKeyChange`).  
4. Legacy fake keys (`kyber512_pub_…`) are rejected.

---

## 8. Quantum RNG (ANU) integration

**API:** `https://qrng.anu.edu.au/API/jsonI.php?length=32&type=hex16`  
**HTTP client:** OkHttp, connect/read timeout **5 seconds**.

### Fetch behaviour

1. GET ANU JSON; concatenate `data[]` hex strings into one block.  
2. Insert `entropy_reserve` row: `id=UUID`, `hexBits`, `source="ANU_QUANTUM_CLOUD"`, `byteLength`, `fetchedTimestamp`.  
3. Increment `user_profile.qrngEntropyBalance` by `byteLength`.

### Consume behaviour (`consumeEntropyForMessage(16)`)

1. Load entropy blocks oldest-first.  
2. Take 16 bytes (32 hex chars); if a block is partially used, rewrite leftover; delete empty/invalid blocks.  
3. On success: decrement balance by 16; return `(bytes, fromQrng=true)`.  
4. On empty reserve: `SecureRandom` 16 bytes; return `(bytes, fromQrng=false)`.  
   - Note: entity allows `source="PRNG_FALLBACK"` but current code **does not write** a PRNG block on fallback.

### UI security states (`QrngSecurityState`)

| State | Balance | Label | Disclosure (summary) |
|-------|---------|-------|----------------------|
| `QUANTUM_FULL_RESERVE` | ≥ 32 | `"Quantum-Secured (QRNG)"` | Keys combine ANU quantum entropy… |
| `QUANTUM_CACHE_LOW` | 1–31 | `"Quantum Reserve Low"` | Reserve running low… |
| `CLASSICAL_PRNG_DEGRADED` | 0 | `"Classical PRNG Fallback"` | Quantum entropy reserve empty; using device CSPRNG… |

Settings derives `messagesRemaining ≈ entropyBalance / 16`. Refresh status: `"+32 bytes"` on success.

```mermaid
flowchart TD
  A[App online] --> B[GET ANU API<br/>length=32 type=hex16]
  B --> C[Store hex blocks in entropy_reserve]
  C --> D[Update user_profile.qrngEntropyBalance]
  E[Send message] --> F{Reserve has ≥16 bytes?}
  F -->|yes| G[Consume 16B salt<br/>qrngUsed=true]
  F -->|no| H[SecureRandom fallback<br/>qrngUsed=false]
  G --> I[HKDF IKM]
  H --> I
```

---

## 9. Cloud / Firebase data model

### Collection map

```mermaid
erDiagram
  USERS ||--o{ FCM_TOKENS : has
  USERS ||--o| USERNAMES : claims
  CONVERSATIONS ||--o{ MESSAGES : contains
  USERS ||--o{ CONVERSATIONS : participates

  USERS {
    string email
    string username
    string usernameLower
    string displayName
    int avatarId
    string kyberPublicKey
    string kyberFingerprint
    string kemAlg
    timestamp createdAt
    timestamp updatedAt
  }

  USERNAMES {
    string uid
    string username
    timestamp createdAt
  }

  FCM_TOKENS {
    string token
    string platform
    timestamp updatedAt
  }

  CONVERSATIONS {
    list participants
    map participantUsernames
    map participantAvatars
    string lastMessageText
    timestamp lastMessageAt
    string lastSenderId
    timestamp createdAt
  }

  MESSAGES {
    string senderId
    string recipientId
    timestamp createdAt
    string alg
    string kemCiphertext
    string iv
    string ciphertext
    string fingerprint
    string qrngSalt
    bool qrngUsed
    string transport
    int hopCount
    int ttl
  }
```

### Paths

| Path | ID scheme |
|------|-----------|
| `users/{userId}` | Firebase Auth UID |
| `users/{userId}/fcmTokens/{tokenId}` | `SHA-256(token).take(40)` |
| `usernames/{usernameLower}` | Lowercased username |
| `conversations/{conversationId}` | `sorted(uidA, uidB).join("_")` via `ConversationIds.forUsers` |
| `conversations/{id}/messages/{messageId}` | Client-generated message id |

### Conversation preview privacy

For E2EE sends, cloud `lastMessageText` is set to the literal **`"Encrypted message"`** (not plaintext).

### Index

`conversations`: `participants` ARRAY_CONTAINS + `lastMessageAt` DESC (`firestore.indexes.json`).

---

## 10. Local Room database

- **Name:** `quantum_mesh_db`  
- **Version:** `4`  
- **Migration policy:** `fallbackToDestructiveMigration(dropAllTables = true)`  
- **DAO:** `MessengerDao` (single)  
- **Schema export:** `exportSchema = false`  
- **Full column tables:** see [§31](#31-room-column-level-schemas)  
- **DAO method catalog:** see [§30](#30-messengerdao-api-catalog)

```mermaid
erDiagram
  USER_PROFILE ||--o{ ENTROPY_RESERVE : consumes
  USER_PROFILE ||--o{ PEER_KEYS : trusts
  LOCAL_CONVERSATIONS ||--o{ LOCAL_MESSAGE_CACHE : shows
  LOCAL_CONVERSATIONS ||--o{ MESH_OUTBOX : queues

  USER_PROFILE {
    int id PK "always 1"
    string username
    string kyberPrivateKey
    int qrngEntropyBalance
    bool isSetupComplete
  }

  PEER_KEYS {
    string uid PK
    string kyberPublicKey
    string kyberFingerprint
    bool keyChangedWarning
  }

  ENTROPY_RESERVE {
    string id PK
    string hexBits
    string source
    int byteLength
  }

  LOCAL_CONVERSATIONS {
    string id PK
    string otherUid
    string otherUsername
    int otherAvatarId
    string lastMessageText
    long lastMessageAt
    string otherKyberFingerprint
  }

  LOCAL_MESSAGE_CACHE {
    string messageId PK
    string conversationId
    string plaintext
    string deliveryStatus
    string transport
    string senderId
    bool qrngUsed
    int hopCount
  }

  MESH_OUTBOX {
    string messageId PK
    string conversationId
    string status
    int hopCount
    int ttl
    string plaintextCache
    bool originatedLocally
  }

  MESH_SEEN_IDS {
    string messageId PK
    long seenAt
  }
```

### Active tables (hybrid path)

| Table | Role |
|-------|------|
| `user_profile` | Local identity + **private key** + QRNG balance (PK `id=1`, not uid) |
| `peer_keys` | TOFU public keys |
| `entropy_reserve` | ANU entropy blocks (`hexBits`) |
| `local_conversations` | Offline conversation list |
| `local_message_cache` | Plaintext for UI + decrypt skip |
| `mesh_outbox` | BLE queue / relay copies |
| `mesh_seen_ids` | Loop prevention |

### Legacy / unused by current hybrid path

| Table | Notes |
|-------|--------|
| `mesh_peers` | DAO exists; no active callers |
| `messages` | Legacy Room message model; unused by hybrid controller |

### Status vocabularies

**Outbox:** `QUEUED_BLE` → `HOPPING` → `DELIVERED_BLE` / `SYNCED_CLOUD`  
**Cache:** `SENDING`, `QUEUED_BLE`, `HOPPING`, `DELIVERED`, `DELIVERED_BLE`, `SYNCED_CLOUD`, `FAILED`

### Balance seeding quirk

| Source | `qrngEntropyBalance` |
|--------|----------------------|
| Entity default | `128` |
| `initializeApp` new profile | seeds **`64`** |
| After ANU fetch | += actual `byteLength` |

---

## 11. Hybrid messaging controller

`HybridMessagingController` is the product’s messaging brain.

```mermaid
flowchart TB
  START[start] --> NET[Observe NetworkConnectivity]
  START --> DEL[Collect mesh deliveredLocally]
  START --> RADIO[maybeStartMeshRadio]

  NET -->|online| FLUSH[flushOutboxToFirebase]
  FLUSH --> STOP{Pending outbox?}
  STOP -->|no| OFF[Stop MeshRelayService + BLE]
  STOP -->|yes| KEEP[Keep mesh until flushed]
  NET -->|offline| RADIO2[Start mesh if enabled]

  SEND[sendSecureMessage] --> ENC[Encrypt ML-KEM+AES+QRNG]
  ENC --> CACHE[Insert local_message_cache]
  CACHE --> ONLINE{Online?}
  ONLINE -->|yes| CLOUD[ChatRepository.sendEncryptedEnvelope]
  ONLINE -->|no| BLEQ[meshManager.enqueueOutgoing + start FGS]

  OBS[observeConversationMessages] --> M1[Firestore envelopes]
  OBS --> M2[Outbox flow]
  OBS --> M3[Local cache flow]
  M1 & M2 & M3 --> MERGE[Merge + decrypt + conditional cache write]
```

### Message observe merge rules

1. Seed from **local plaintext cache** (offline-first).  
2. Overlay **Firestore envelopes** (decrypt if recipient; use cache if present).  
3. Overlay **outbox** for sender status / BLE previews.  
4. Persist to cache **only when new or changed** (avoids Room↔Flow feedback loops that caused slow UI / battery burn).

### Conversation list merge

`observeMergedConversations` = local Room ∪ Firestore cloud (cloud wins on same id; local enables offline home). Cloud rows are cached to Room off the hot path, skipping unchanged writes.

### Public API behaviour

| Method | Behaviour |
|--------|-----------|
| `start()` | Observe connectivity → flush + maybe stop mesh when online; start mesh when offline; collect `deliveredLocally` → cache + preview; initial `maybeStartMeshRadio()` |
| `setMeshEnabled(Boolean)` | Writes prefs `mesh_relay_enabled`; enable → `maybeStartMeshRadio(force=true)`; disable → stop FGS + mesh |
| `isMeshEnabled()` | Reads prefs (default **false**) |
| `maybeStartMeshRadio(force)` | Requires enabled + BLE runtime perms + (`force` OR offline OR pending outbox) |
| `cacheConversation` | No-op write if all compared fields unchanged |
| `observeMergedConversations` | Combine cloud∪local; async cache cloud rows |
| `observeConversationMessages` | Merge cache → envelopes → outbox; conditional cache insert; decrypt rules below |
| `sendSecureMessage` | Consume 16B QRNG; encrypt; local cache; online→Firestore→`SYNCED_CLOUD`; offline→enqueue+start mesh |
| `flushOutboxToFirebase` | Only `originatedLocally` pending rows; force `transport=CLOUD` |
| `touchConversationPreview` | Updates existing local conversation preview (`take(120)`) only |

### Decrypt overlay rules (observe path)

| Case | UI text |
|------|---------|
| `alg == LEGACY_PLAINTEXT` | `ciphertextHex` treated as plaintext |
| Local cache hit | Cached plaintext |
| `recipientUid == me` | Decrypt with private key; fail → `"[Unable to decrypt]"` |
| `senderUid == me` without cache | `"[Encrypted message]"` (`decryptFailed=true`) |
| Other | `"[Encrypted message]"` placeholder |

---

## 12. Online (production cloud) message path

```mermaid
sequenceDiagram
  participant A as Sender App
  participant HY as HybridMessagingController
  participant K as KyberEngine
  participant FS as Firestore
  participant CF as Cloud Function
  participant FCM as FCM
  participant B as Recipient App

  A->>HY: sendSecureMessage(plaintext)
  HY->>K: encryptMessage(recipientPubKey, optional QRNG)
  HY->>HY: cache plaintext locally (SENDING)
  HY->>FS: write conversations/{id}/messages/{mid} envelope
  HY->>FS: update conversation lastMessage* = "Encrypted message"
  HY->>HY: status SYNCED_CLOUD
  FS->>CF: onDocumentCreated
  Note over CF: Current CF expects message.text;<br/>E2EE docs have no text → may skip push
  CF-->>FCM: multicast (if text present)
  FCM-->>B: push (ideal path)
  B->>FS: snapshot listener on messages
  B->>K: decryptMessage(privateKey)
  B->>B: insert local_message_cache
  B->>A: UI shows delivered thread (via listeners)
```

### What production stores

| Stored in Firestore | Not stored |
|---------------------|------------|
| Ciphertext, KEM CT, IV, fingerprint, salt, meta | Plaintext body |
| Public keys + usernames | Private keys |
| FCM tokens | ANU entropy blocks |
| Conversation metadata | Full peer TOFU history |

---

## 13. Offline BLE mesh path

### Packet format (`MeshPacket`)

JSON UTF-8 over Nordic UART-style GATT:

| JSON field | Meaning |
|------------|---------|
| `messageId`, `senderUid`, `recipientUid` | Identity / routing |
| `ttl`, `hopCount` | Hop budget |
| `alg`, `kemCiphertext`, `iv`, `ciphertext`, `fingerprint` | Same crypto envelope |
| `qrngSalt`, `qrngUsed` | Entropy metadata |
| `conversationId` | Local cache key |
| `createdAt` | Ordering |

**Framing:** payload bytes + `0x00` delimiter; GATT writes chunked (~180 bytes).

**Service UUIDs (Nordic UART-style):**

- Service: `6e400001-b5a3-f393-e0a9-e50e24dcca9e`  
- Packet write: `6e400002-…`  
- Identity read: `6e400003-…`  

Advertise service data: `"uid|fingerprint"` truncated to **20 bytes**.

### Hop / TTL algorithm

```mermaid
flowchart TD
  R[Receive packet] --> SEEN{messageId in mesh_seen_ids?}
  SEEN -->|yes| DROP[Drop duplicate]
  SEEN -->|no| MARK[Mark seen]
  MARK --> DEST{recipientUid == me?}
  DEST -->|yes| DEC[Decrypt with private key]
  DEC --> CACHE[local_message_cache DELIVERED_BLE]
  CACHE --> STOP[Do NOT forward]
  DEST -->|no| TTL{ttl <= 1?}
  TTL -->|yes| EXPIRE[Stop forwarding]
  TTL -->|no| FWD[ttl-1, hopCount+1]
  FWD --> OUT[Write mesh_outbox + broadcast to neighbors]
```

Default **ttl = 5**. Relays see ciphertext JSON only — they cannot decrypt without the recipient private key.

### BLE power profile

| Setting | Value |
|---------|--------|
| Advertise mode | `ADVERTISE_MODE_LOW_POWER` |
| TX power | `ADVERTISE_TX_POWER_LOW` |
| Scan mode | `SCAN_MODE_LOW_POWER` |
| FGS flush interval | 60 seconds |
| Start policy | Mesh enabled + BLE perms + (offline **or** pending outbox **or** forced enable) |
| Stop policy | Back online **and** no pending originated outbox |

---

## 14. Cloud ↔ mesh sync

```mermaid
flowchart LR
  subgraph Offline
    Q[mesh_outbox QUEUED_BLE/HOPPING] --> BLE[BLE hops to recipient]
  end

  subgraph Back_Online
    NET[Network validated] --> FLUSH[flushOutboxToFirebase]
    FLUSH --> FS[(Firestore envelope transport=CLOUD)]
    FS --> SYNC[Mark outbox SYNCED_CLOUD]
    SYNC --> STOP[Stop mesh radio if empty]
  end

  Q --> NET
```

Only rows with `originatedLocally = true` and pending BLE statuses are flushed as the authoritative cloud copy.

---

## 15. Notifications

```mermaid
flowchart TB
  subgraph In_Process
    W[IncomingMessageWatcher<br/>Firestore conversations listener]
    W --> AT{ActiveChatTracker<br/>viewing this chat?}
    AT -->|yes| SKIP[Suppress]
    AT -->|no| N1[NotificationHelper<br/>body = lastMessageText]
  end

  subgraph Killed_or_Background
    FS[New message doc] --> CF[notifyOnNewMessage]
    CF --> FCM[FCM multicast]
    FCM --> SVC[QuantumMessagingService]
    SVC --> AT2{Active chat?}
    AT2 -->|no| N2[Show notification]
  end
```

| Component | Role |
|-----------|------|
| `QuantumMessagingService` | FCM `onNewToken` + `onMessageReceived` |
| `IncomingMessageWatcher` | Process-alive conversation listener; skips first snapshot |
| `ActiveChatTracker` | AtomicReference of open conversation id |
| `NotificationHelper` | Channel `messages` (HIGH); deep link extra |
| `FcmTokenRepository` | Sync/clear `users/{uid}/fcmTokens` |

**Known production gap:** Cloud Function requires `message.text`. Encrypted envelopes do **not** write `text`, so **killed-app FCM from the function is often skipped**. In-process watcher still notifies using conversation `lastMessageText` (`"Encrypted message"`).

---

## 16. UI layer & ViewModel

### Screens

| Screen | Responsibility |
|--------|----------------|
| `OnboardingFlowScreen` | Splash, value props, permissions, auth, profile, keygen |
| `HomeScreen` | Conversation list, username search, start chat |
| `ChatThreadScreen` | Message list, send, transport hints, peer-key warning, offline/mesh banner |
| `SettingsScreen` | Profile, fingerprint, QRNG status/refresh, mesh toggle, sign-out |

### `MessengerViewModel` map

```mermaid
mindmap
  root((MessengerViewModel))
    Session
      Bootstrap local profile
      Route onboarding
      Sign in / out
    Directory
      Search users debounce 300ms
      Start chat optimistic open
      TOFU peer key refresh
    Messaging
      openConversation id-guarded
      activeMessages flatMapLatest
      sendMessage capture ids
    Hybrid
      Start HybridMessagingController
      Mesh enable toggle
      QRNG fetch
    Notifications
      FCM token sync
      ActiveChatTracker updates
```

### Wrong-chat race (fixed architecture rule)

Any async update after `openConversation(openedId)` **must** check `_activeConversationId == openedId` before mutating header/peer-key UI. Starting a chat opens immediately with deterministic `ConversationIds.forUsers` so Firestore latency cannot yank navigation later.

---

## 17. Network connectivity policy

`NetworkConnectivity`:

- **Online** = `NET_CAPABILITY_INTERNET` **and** `NET_CAPABILITY_VALIDATED`
- Exposed as `isOnline(context)` and `observe(context): Flow<Boolean>`

Drives:

| Decision | Online | Offline |
|----------|--------|---------|
| Send transport | Firestore CLOUD | BLE outbox |
| Mesh radio | Stop if outbox empty | Start if mesh enabled |
| Peer key fetch | May hit Firestore | Use Room TOFU only |
| QRNG refresh | Allowed | Use reserve / CSPRNG |

---

## 18. Security model & threat notes

```mermaid
flowchart TB
  subgraph Trusted_Endpoints
    DEV[Device private key in Room]
    PEER[Peer device private key]
  end

  subgraph Semi_Trusted
    FS[(Firestore ciphertext + public keys)]
    RELAY[BLE relay phones]
  end

  subgraph Untrusted
    NET[Network observers]
    MAL[Malicious username lookalikes]
  end

  DEV -->|decrypt own inbox| OK[Plaintext]
  PEER -->|decrypt addressed mail| OK
  FS -.->|cannot decrypt E2EE| X1[No plaintext]
  RELAY -.->|sees JSON+ciphertext| X1
  MAL -->|TOFU warning on key change| WARN[User verify fingerprint]
```

| Guarantee | Status |
|-----------|--------|
| Server cannot read E2EE message bodies | Yes (ciphertext only) |
| Relays cannot read bodies | Yes (no recipient private key) |
| Private keys leave device | No |
| Cryptographic sender authentication beyond ciphertext | Limited (not signed identity beyond TOFU of recipient key) |
| Conversation list privacy of previews | Cloud shows `"Encrypted message"` |
| Username uniqueness | Enforced by `usernames` collection + rules |

---

## 19. Firestore security rules

High-level intent encoded in `firestore.rules`:

| Resource | Read | Write |
|----------|------|-------|
| `users/{uid}` | Any signed-in user | Owner only; schema-validated; no private keys |
| `users/{uid}/fcmTokens/*` | Owner | Owner |
| `usernames/{name}` | Signed-in | Create once by claimant; no update; owner delete |
| `conversations/{id}` | Participants | Create must include self; participants/usernames/avatars/createdAt immutable on update |
| `messages/{id}` | Participants | Create encrypted **or** legacy plaintext; **no update/delete** |

Encrypted create schema requires: `senderId == auth.uid`, non-empty `kemCiphertext` / `iv` / `ciphertext`, bool `qrngUsed`, int `hopCount`/`ttl`, etc.

Legacy plaintext (`senderId`, `text`, `createdAt`) remains allowed for migration window.

---

## 20. Cloud Functions

**Export:** `notifyOnNewMessage`  
**Trigger:** `onDocumentCreated("conversations/{conversationId}/messages/{messageId}")`  
**Runtime:** Firebase Functions v2 + Admin SDK  

**Behaviour:**

1. Read `senderId` + `text`  
2. If missing → **skip**  
3. Load conversation participants → recipients ≠ sender  
4. Collect FCM tokens under each recipient  
5. `sendEachForMulticast` with Android channel `messages`, clickAction `OPEN_CHAT`  
6. Delete stale registration tokens  

**Alignment work needed for E2EE:** function should notify on encrypted docs without plaintext (e.g. body = `"Encrypted message"`), matching conversation preview semantics.

---

## 21. Background services & battery

| Mechanism | Behaviour | Battery impact |
|-----------|-----------|----------------|
| `MeshRelayService` | FGS type `connectedDevice`, notif id 42, flush every 60s | Medium while running; stopped when online+empty |
| BLE advertise/scan | LOW_POWER modes | Reduced vs BALANCED |
| Firestore listeners | Chat list + open thread + watcher | Scales with open chats / signed-in process |
| IncomingMessageWatcher | Only while process alive + signed in | Low–medium |
| FCM | Intended for killed state | Low when idle |
| Local cache writes | Conditional / batched | Avoids hot loop |

**Permissions of note:** `POST_NOTIFICATIONS`, BLE `SCAN`/`CONNECT`/`ADVERTISE` (API 31+), `ACCESS_FINE_LOCATION`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`.

Mesh defaults off in prefs; `MainActivity` enables after BLE permission grant.

---

## 22. Build, dependencies & configuration

| Item | Value |
|------|--------|
| Root project name | QuantumMesh |
| AGP | 9.1.1 |
| Kotlin | 2.2.10 |
| KSP | 2.3.5 |
| compileSdk / targetSdk | 36 |
| minSdk | 24 |
| Java compatibility | 11 |
| versionCode / versionName | 1 / 1.0 |
| Compose BOM | 2024.09.00 |
| Firebase BOM | 34.15.0 |
| Room | 2.7.0 |
| BouncyCastle | `org.bouncycastle:bcprov-jdk18on:1.79` |
| OkHttp | 4.10.0 (ANU fetch) |
| Retrofit / Moshi | 2.12.0 / 1.15.2 (catalog; not on critical hybrid path) |
| Coroutines | 1.10.2 (+ play-services) |
| Lifecycle / Activity Compose | 2.8.7 / 1.10.1 |
| core-ktx | 1.18.0 |
| Google Services plugin | 4.5.0 (missing JSON → WARN) |
| Secrets plugin | 2.0.1 (`.env` / `.env.example`) |
| Gradle wrapper | 9.3.1 |
| Product flavors | **none** |

**Firebase SDKs used in app code:** Auth, Firestore, Messaging  
**On classpath but unused in app init:** `firebase-ai`, App Check Recaptcha  

**Signing:**

| Build | Keystore | Alias / password |
|-------|----------|------------------|
| release | `KEYSTORE_PATH` or `${rootDir}/my-upload-key.jks` | alias `upload`; `STORE_PASSWORD` / `KEY_PASSWORD` |
| debug | `${rootDir}/debug.keystore` | `androiddebugkey` / `android` |

**Release minify:** `isMinifyEnabled = false`  
**Room upgrades:** destructive (data wipe on schema bump)  
**Firebase project:** `quantum-7b060`

---

## 23. Local vs production behaviour matrix

| Concern | On device (local) | In production (cloud) |
|---------|-------------------|------------------------|
| Private ML-KEM key | Room `user_profile` | Never |
| Public ML-KEM key | Room + Settings UI | `users/{uid}.kyberPublicKey` |
| Message plaintext | `local_message_cache` / outbox `plaintextCache` (sender) | Not stored (E2EE path) |
| Message ciphertext | Outbox copy while hopping | `conversations/.../messages` |
| Conversation list | `local_conversations` + merge | `conversations` query by participant |
| Peer trust | TOFU `peer_keys` | Public key directory only |
| Entropy | `entropy_reserve` + balance field | ANU API fetch only |
| Offline delivery | BLE mesh multi-hop | N/A until flush |
| Online delivery | Immediate Firestore write | Snapshot listeners + (intended) FCM |
| Auth session | Firebase Auth SDK persistence | Firebase Auth backend |
| Push tokens | Device FCM SDK | `users/{uid}/fcmTokens` |
| Mesh radio | Local BLE + FGS | Not cloud-mediated |
| Security enforcement | Client crypto + OS sandbox | Firestore rules + Auth |

### Environment notes

- Repo targets **real** Firebase project `quantum-7b060` (no emulator block in `firebase.json`).  
- ANU QRNG is a **live HTTPS** dependency when refreshing entropy.  
- Debug/release signing via keystore env / debug keystore; not part of crypto trust model.

---

## 24. Sequence diagrams (end-to-end)

### 24.1 New user bootstrap

```mermaid
sequenceDiagram
  participant U as User
  participant UI as Onboarding UI
  participant VM as ViewModel
  participant Auth as Firebase Auth
  participant Dir as UserDirectory
  participant FS as Firestore
  participant K as KyberEngine
  participant Q as QrngEngine
  participant Room as Room

  U->>UI: Splash → permissions → email signup
  UI->>VM: signUp(email, password)
  VM->>Auth: createUser
  U->>UI: username + avatar
  UI->>VM: complete profile / keygen
  VM->>K: generate ML-KEM-512 keypair
  VM->>Room: store private+public keys
  VM->>Dir: claimUsername + publish public key
  Dir->>FS: transaction usernames + users
  VM->>Q: fetch ANU entropy
  Q->>Room: entropy_reserve
  VM->>UI: onboarding COMPLETED → Home
```

### 24.2 Start chat + first online message

```mermaid
sequenceDiagram
  participant A as Alice
  participant VM as ViewModel
  participant Dir as Directory
  participant Chat as ChatRepository
  participant HY as Hybrid
  participant FS as Firestore
  participant B as Bob App

  A->>VM: search @bob
  VM->>Dir: searchUsers
  A->>VM: startChatWithUser(bob)
  Note over VM: Open immediately with ConversationIds.forUsers
  VM->>Chat: getOrCreateConversation (background)
  Chat->>FS: conversations/{alice_bob}
  A->>VM: sendMessage("hello")
  VM->>HY: sendSecureMessage
  HY->>FS: encrypted message doc
  FS-->>B: snapshot
  B->>B: decrypt + show
```

### 24.3 Offline mesh delivery then cloud catch-up

```mermaid
sequenceDiagram
  participant A as Alice offline
  participant Out as mesh_outbox
  participant R1 as Relay phone
  participant B as Bob
  participant FS as Firestore

  A->>Out: encrypt + QUEUED_BLE
  A->>R1: BLE GATT write packet ttl=5
  R1->>R1: seen? forward ttl=4
  R1->>B: BLE write
  B->>B: decrypt, cache, stop forward
  Note over A: Later Alice online
  A->>FS: flushOutboxToFirebase
  A->>A: mark SYNCED_CLOUD, stop mesh if empty
  FS-->>B: cloud copy available for multi-device / history
```

### 24.4 Component collaboration (class-level)

```mermaid
classDiagram
  class MessengerViewModel {
    +openConversation()
    +sendMessage()
    +startChatWithUser()
    +setMeshRelayEnabled()
  }
  class HybridMessagingController {
    +start()
    +sendSecureMessage()
    +observeConversationMessages()
    +flushOutboxToFirebase()
  }
  class KyberEngine {
    +generateKeyPair()
    +encryptMessage()
    +decryptMessage()
  }
  class QrngEngine {
    +fetchOnline()
    +consumeEntropyForMessage()
  }
  class ChatRepository {
    +observeConversations()
    +observeEncryptedEnvelopes()
    +sendEncryptedEnvelope()
    +getOrCreateConversation()
  }
  class MeshNetworkManager {
    +enqueueOutgoing()
    +flushOutboxToNeighbors()
    +deliveredLocally
  }
  class BleMeshTransport {
    +start()
    +broadcastPacket()
  }
  class MeshRelayService {
    +start()/stop()
    +60s flush loop
  }
  class AppDatabase {
    +MessengerDao
  }

  MessengerViewModel --> HybridMessagingController
  MessengerViewModel --> ChatRepository
  HybridMessagingController --> KyberEngine
  HybridMessagingController --> QrngEngine
  HybridMessagingController --> ChatRepository
  HybridMessagingController --> MeshNetworkManager
  HybridMessagingController --> AppDatabase
  MeshNetworkManager --> BleMeshTransport
  MeshNetworkManager --> AppDatabase
  MeshRelayService --> MeshNetworkManager
```

---

## 25. Known gaps & technical debt

| # | Item | Impact |
|---|------|--------|
| 1 | Cloud Function skips messages without `text` | Killed-app push unreliable for E2EE |
| 2 | Sender cannot re-decrypt own cloud envelopes without local cache | Shows `[Encrypted message]` on fresh install |
| 3 | Room destructive migrations | Schema bump wipes local keys/cache |
| 4 | Legacy plaintext message schema still allowed by rules | Migration window risk |
| 5 | `mesh_peers` / Room `messages` unused | Dead schema weight |
| 6 | `firebase-ai` / App Check unused | Dead dependencies |
| 7 | Identity advertise truncated to 20 bytes | Long uid/fingerprint may truncate |
| 8 | Mesh delivery is best-effort (no E2E ACK protocol) | Status is local/heuristic |
| 9 | QRNG balance may be seeded (64/128) before ANU bytes exist | UI can overstate quantum reserve |
| 10 | Release minify disabled | Larger APK; limited obfuscation |
| 11 | `QuantumMeshApp` initially binds mesh with **null** private key | Early BLE receive may fail decrypt until ViewModel `updateLocalKeys` |
| 12 | `_meshEnabled` StateFlow default `true` vs prefs default `false` | Brief UI/prefs mismatch until prefs load |
| 13 | `PRNG_FALLBACK` source string never written | Entity supports it; consume path does not insert |
| 14 | `android:allowBackup="true"` with private keys in Room | Backup / device-transfer exposure risk |
| 15 | CF `clickAction: OPEN_CHAT` with no matching Activity intent-filter | Relies on data payload + `EXTRA_CONVERSATION_ID` path only |
| 16 | Conversation list from Firestore does not populate `otherKyberFingerprint` | Fingerprint filled from TOFU / open-chat fetch |
| 17 | Avatar range: rules/Firestore 0–4; entity comment says 0–5 | Minor inconsistency |
| 18 | No Firestore composite index for username search | Uses simple prefix range on `usernameLower` |

---

## 26. Glossary

| Term | Meaning |
|------|---------|
| **ML-KEM / Kyber** | NIST post-quantum key encapsulation mechanism used for per-message shared secrets |
| **AES-GCM** | Authenticated encryption for message bodies |
| **HKDF** | Key derivation from KEM shared secret (+ optional QRNG salt) |
| **QRNG** | Quantum random numbers from ANU API, used as HKDF salt |
| **TOFU** | Trust On First Use — cache peer public key; warn on change |
| **Envelope** | Ciphertext package stored in Firestore / carried on BLE |
| **Hybrid messaging** | Automatic CLOUD vs BLE selection based on connectivity |
| **Mesh hop / TTL** | Multi-phone store-and-forward until recipient or TTL exhausted |
| **Outbox** | Local queue of envelopes awaiting BLE relay and/or cloud sync |
| **FGS** | Foreground Service required for ongoing BLE mesh on modern Android |
| **ConversationId** | Deterministic `uidA_uidB` with sorted UIDs |
| **TOFU** | Trust On First Use peer public-key cache |
| **FGS** | Foreground Service (`connectedDevice`) for BLE mesh |
| **Validated network** | Android `NET_CAPABILITY_VALIDATED` — used as “online” |

---

## 27. AndroidManifest & runtime permissions

### Declared permissions

| Permission | Purpose |
|------------|---------|
| `INTERNET` | Firebase + ANU HTTPS |
| `ACCESS_NETWORK_STATE` | Online/offline policy |
| `BLUETOOTH` / `BLUETOOTH_ADMIN` | Legacy BLE (pre-S) |
| `BLUETOOTH_SCAN` (`neverForLocation`) | Scan mesh peers (API 31+) |
| `BLUETOOTH_ADVERTISE` | Advertise mesh identity |
| `BLUETOOTH_CONNECT` | GATT connect/write |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Pre-S BLE scan requirement + onboarding |
| `POST_NOTIFICATIONS` | Message + mesh notifications (API 33+) |
| `FOREGROUND_SERVICE` | Mesh FGS |
| `FOREGROUND_SERVICE_CONNECTED_DEVICE` | FGS type for BLE relay |

### Features & application flags

| Item | Value |
|------|-------|
| Feature | `android.hardware.bluetooth_le` **required=false** |
| Application class | `.QuantumMeshApp` |
| `allowBackup` | `true` (see gap: private keys in Room) |
| Backup XML | `@xml/backup_rules`, `@xml/data_extraction_rules` |
| Theme | `Theme.MyApplication` |

### Components

| Component | Config |
|-----------|--------|
| `MainActivity` | `exported=true`, `launchMode=singleTop`, `windowSoftInputMode=adjustResize`, MAIN/LAUNCHER |
| `QuantumMessagingService` | `exported=false`, filter `com.google.firebase.MESSAGING_EVENT` |
| `MeshRelayService` | `exported=false`, `foregroundServiceType=connectedDevice` |
| Receivers | none |
| meta-data | `com.google.firebase.messaging.default_notification_channel_id` = `"messages"` |

### Runtime permission flow (`MainActivity`)

```mermaid
flowchart TD
  LAUNCH[onCreate] --> N[Request POST_NOTIFICATIONS if API 33+]
  LAUNCH --> B{API 31+?}
  B -->|yes| BLE[Request SCAN + CONNECT + ADVERTISE]
  B -->|no| LOC[Request ACCESS_FINE_LOCATION]
  BLE -->|granted| MESH[viewModel.setMeshRelayEnabled true]
  LOC -->|granted| MESH
  LAUNCH --> DL[handleNotificationIntent]
```

---

## 28. QuantumMeshApp init order & key caches

```mermaid
sequenceDiagram
  participant OS
  participant App as QuantumMeshApp
  participant NH as NotificationHelper
  participant Room
  participant Mesh as MeshNetworkManager
  participant Watch as IncomingMessageWatcher
  participant Auth as FirebaseAuth

  OS->>App: onCreate
  App->>App: instance = this
  App->>NH: ensureChannels (messages)
  App->>Room: getDatabase quantum_mesh_db
  App->>Mesh: construct(dao, appScope)
  App->>Mesh: bind(uid?, privateKey=null, fingerprint=null)
  App->>App: launch: re-bind from cached/profile keys
  App->>Watch: construct
  App->>Auth: addAuthStateListener
  Auth-->>App: signed in → Watch.start(uid)
  Auth-->>App: signed out → Watch.stop()
```

### Static caches

| Field | Type | Writer | Consumer |
|-------|------|--------|----------|
| `QuantumMeshApp.instance` | Application | `onCreate` | Services, helpers |
| `cachedPrivateKey` | `@Volatile String?` | `updateLocalKeys` / profile seed | Mesh decrypt bind |
| `cachedPublicKey` | `@Volatile String?` | same | Fingerprint / advertise |

**Critical:** first mesh `bind` may have **null** private key until ViewModel calls `updateLocalKeys` after `initializeApp`. Early offline receives can fail decrypt until keys are loaded.

`appScope` = `CoroutineScope(SupervisorJob() + Dispatchers.IO)`.

---

## 29. SharedPreferences inventory

**File name:** `quantum_mesh_prefs`

| Key | Type | Default | Written by | Read by |
|-----|------|---------|------------|---------|
| `mesh_relay_enabled` | Boolean | `false` | `HybridMessagingController.setMeshEnabled`, MainActivity after BLE grant | `isMeshEnabled`, UI mesh toggle |
| `onboarding_intro_done` | Boolean | `false` | ViewModel after intro carousel | Routing (`routeFromLocalState`) |

---

## 30. MessengerDao API catalog

### `user_profile`
- `getUserProfileFlow(): Flow<UserProfileEntity?>`
- `getUserProfile(): UserProfileEntity?`
- `insertOrUpdateUserProfile(profile)`

### `mesh_peers` (legacy)
- `getAllPeersFlow()`, `getPeerById`, `insertOrUpdatePeer`, `insertPeers`, `clearUnreadCount`

### `messages` (legacy)
- `getMessagesForPeerFlow`, `insertMessage`, `updateMessageStatus`, `getLatestMessage`

### `entropy_reserve`
- `getAllEntropyBlocksFlow`, `getEntropyBlocksOldestFirst`, `insertEntropyBlock`, `deleteEntropyBlock`

### `peer_keys`
- `getPeerKey(uid)`, `getAllPeerKeysFlow()`, `insertOrUpdatePeerKey`

### `mesh_outbox`
- `getPendingOutbox()` — status in `QUEUED_BLE` / `HOPPING`
- `getLocalPendingOutbox()` — `originatedLocally=1` + pending
- `getOutboxForConversationFlow(conversationId)`
- `getOutboxById`, `insertOutbox`
- `updateOutboxStatus`, `updateOutboxHop(ttl, hopCount, now, status)`

### `mesh_seen_ids`
- `countSeen(messageId)`, `insertSeen`

### `local_message_cache`
- `insertLocalMessageCache`, `getLocalMessageCache`, `getLocalMessageCacheFlow`
- `getLocalMessageById`, `updateLocalMessageStatus`

### `local_conversations`
- `insertOrUpdateLocalConversation`, `getLocalConversationsFlow`, `getLocalConversation`

---

## 31. Room column-level schemas

### `user_profile`

| Column | Type | Default / notes |
|--------|------|-----------------|
| `id` | Int PK | **always `1`** (singleton row) |
| `username` | String | `""` |
| `displayName` | String | `""` |
| `avatarId` | Int | `0` (comment in code: 0–5; cloud rules: 0–4) |
| `kyberPublicKey` | String | `""` |
| `kyberPrivateKey` | String | `""` — **never sync to cloud** |
| `qrngEntropyBalance` | Int | entity default `128`; init may seed `64` |
| `isSetupComplete` | Boolean | `false` |
| `createdTimestamp` | Long | now |

### `peer_keys`

| Column | Type | Default |
|--------|------|---------|
| `uid` | String PK | |
| `username` | String | `""` |
| `kyberPublicKey` | String | |
| `kyberFingerprint` | String | |
| `kemAlg` | String | `"ML-KEM-512"` |
| `firstSeenAt` | Long | now |
| `lastVerifiedAt` | Long | now |
| `keyChangedWarning` | Boolean | `false` |

### `entropy_reserve`

| Column | Type | Notes |
|--------|------|-------|
| `id` | String PK | UUID |
| `hexBits` | String | Hex entropy |
| `source` | String | `"ANU_QUANTUM_CLOUD"` (or unused `"PRNG_FALLBACK"`) |
| `fetchedTimestamp` | Long | |
| `byteLength` | Int | |

### `local_conversations`

| Column | Type | Default |
|--------|------|---------|
| `id` | String PK | conversation id |
| `otherUid` | String | |
| `otherUsername` | String | |
| `otherAvatarId` | Int | `0` |
| `lastMessageText` | String | |
| `lastMessageAt` | Long | |
| `otherKyberFingerprint` | String | `""` |

### `local_message_cache`

| Column | Type | Default |
|--------|------|---------|
| `messageId` | String PK | |
| `conversationId` | String | |
| `plaintext` | String | |
| `createdAt` | Long | |
| `transport` | String | `"CLOUD"` |
| `deliveryStatus` | String | `"SENDING"` |
| `senderId` | String | `""` |
| `isEncrypted` | Boolean | `true` |
| `qrngUsed` | Boolean | `false` |
| `hopCount` | Int | `0` |

### `mesh_outbox`

| Column | Type | Default |
|--------|------|---------|
| `messageId` | String PK | |
| `conversationId` | String | |
| `senderUid` / `recipientUid` | String | |
| `alg` | String | |
| `kemCiphertextHex` / `ivHex` / `ciphertextHex` / `fingerprint` | String | |
| `qrngSaltHex` | String? | null |
| `qrngUsed` | Boolean | false |
| `createdAt` | Long | |
| `ttl` | Int | `5` |
| `hopCount` | Int | `0` |
| `status` | String | `QUEUED_BLE` |
| `plaintextCache` | String | sender-only local preview |
| `lastForwardAt` | Long | `0` |
| `originatedLocally` | Boolean | `true` (false for relay copies) |

### `mesh_seen_ids`

| Column | Type |
|--------|------|
| `messageId` | String PK |
| `seenAt` | Long |

### Legacy `mesh_peers`

`peerId`, `displayName`, `avatarId`, `kyberPublicKey`, `distanceMeters`, `hopCount`, `lastSeenTimestamp`, `isDirect`, `relayedViaNodes`, `statusText` (default `"Online in Mesh"`), `unreadCount`, `lastMessageText`, `lastMessageTimestamp`.

### Legacy `messages`

`id`, `conversationPeerId`, `senderId`, `senderName`, `recipientId`, `recipientName`, `content`, `timestamp`, `status` (`SENDING`/`DELIVERED`/`READ`), `hopCount`, `isRelayed`, `relayedVia`, `encryptedPayloadHex`, `kyberKeyFingerprint`, `qrngEntropyUsed`, `isFromSelf`.

---

## 32. Firestore write maps (exact fields)

### `UserDirectoryRepository.claimUsername` → `users/{uid}`

Creates/updates: `email`, `username`, `usernameLower`, `displayName`, `avatarId`, `updatedAt`, optional `kyberPublicKey` / `kyberFingerprint` / `kemAlg`, `createdAt` on create.  
Also writes `usernames/{usernameLower}`: `uid`, `username`, `createdAt`.  
On rename: deletes previous `usernames/{oldLower}`.

Validation error strings: `"Use 3–20 characters: letters, numbers, or underscore."`, `"That username is already taken."`

### `publishPublicKey`

`kyberPublicKey`, `kyberFingerprint`, `kemAlg`, `updatedAt`.

### `searchUsers`

Prefix query on `usernameLower`, end = `query + "\uf8ff"`, `limit(20)`, min query length 2, exclude self.

### `ChatRepository.getOrCreateConversation` → `conversations/{id}`

| Field | Value |
|-------|-------|
| `participants` | sorted list of 2 uids |
| `participantUsernames` | map uid→username |
| `participantAvatars` | map uid→avatarId |
| `lastMessageText` | `""` on create |
| `lastMessageAt` | `FieldValue.serverTimestamp()` |
| `lastSenderId` | `""` |
| `createdAt` | server timestamp |

Create-only if missing (transaction).

### `sendEncryptedEnvelope` → `messages/{messageId}`

| Field | Source |
|-------|--------|
| `senderId` | envelope |
| `recipientId` | envelope |
| `createdAt` | server timestamp |
| `alg` | envelope |
| `kemCiphertext` | envelope |
| `iv` | envelope |
| `ciphertext` | envelope |
| `fingerprint` | envelope |
| `qrngSalt` | envelope (nullable) |
| `qrngUsed` | envelope |
| `transport` | envelope |
| `hopCount` | envelope |
| `ttl` | envelope |

Conversation update: `lastMessageText="Encrypted message"`, `lastMessageAt` serverTs, `lastSenderId`.

### `FcmTokenRepository`

Path: `users/{uid}/fcmTokens/{sha256(token).take(40)}`  
Fields: `token`, `platform="android"`, `updatedAt`.

### Cloud model types (`CloudModels.kt`)

- `CloudUser` — uid, username, displayName, avatarId, email, kyberPublicKey, kyberFingerprint, kemAlg  
- `CloudConversation` — + `unreadCount` (always 0 from repo today), `otherKyberFingerprint`, `keyChangedWarning`  
- `CloudMessage` — + `decryptFailed`  
- `ConversationIds.forUsers(a,b)` → `listOf(a,b).sorted().joinToString("_")`

---

## 33. ViewModel state, enums & user-facing strings

### Enums

```
OnboardingStep:
  SPLASH,
  VALUE_PROP_1, VALUE_PROP_2, VALUE_PROP_3,
  PERMISSIONS_BLUETOOTH, PERMISSIONS_LOCATION, PERMISSIONS_NOTIFICATIONS,
  AUTH, PROFILE_SETUP, KEY_GENERATION, COMPLETED

MainTab: CHATS, SETTINGS
```

### Supporting state types

| Type | Fields |
|------|--------|
| `AuthUiState` | email, password, isSignUpMode=true, isLoading, errorMessage |
| `PermissionState` | bluetooth, location, notifications |
| `KeyGenProgress` | stepText (default `"Generating your encryption keypair…"`), progressFraction, isOfflineNoticeShown |

### StateFlows / inputs

`userProfile`, `firebaseUser`, `cloudProfile`, `conversations`, `onboardingStep`, `isBootstrapping`, `currentTab`, `activeConversationId`, `activeConversation`, `activeMessages`, `permissionState`, `keyGenProgress`, `authUiState`, `profileError`, `userSearchResults`, `isSearchingUsers`, `chatError`, `peerKeyWarning`, `meshEnabled`, `transportHint`, `statusMessage`, plus mutable `setupNameInput`, `setupAvatarSelected`, `searchQuery`.

### Routing rules

| Condition | Step |
|-----------|------|
| Signed in + local `isSetupComplete` | `COMPLETED` |
| Signed in, incomplete setup | `PROFILE_SETUP` |
| Intro done / setup complete but signed out | `AUTH` |
| Else | `SPLASH` carousel |

Sign-out sets `ignoreAuthRouteUntil = now + 1500ms` to avoid bounce.

### Important user-facing strings

| Context | String |
|---------|--------|
| Auth | `"Enter a valid email…"`, password ≥6, `"Authentication failed."` |
| Open chat online | `"Encrypted end-to-end · cloud sync"` |
| Open chat offline | `"Offline · messages use Bluetooth mesh when nearby"` |
| Send success cloud | `"Sent encrypted (ML-KEM + AES-GCM)"` |
| Send success BLE | `"Sending via Bluetooth mesh…"` |
| Missing peer key online | `"Recipient has no ML-KEM public key yet…"` |
| Missing peer key offline | `"Offline and no saved key for this chat…"` |
| Peer key change | `"Peer key changed. Verify {fp}…"` / `"Warning: @user's encryption key changed…"` |
| Mesh toggle | `"Bluetooth mesh relay enabled/disabled"` (auto-clear ~2.5s) |
| QRNG | `"Contacting ANU Quantum API…"`, `"Quantum entropy pool refreshed (+32 bytes)"` |
| Keygen steps | Claiming username… / Generating ML-KEM… / Fetching quantum… / Finishing… |
| Search | debounce **300ms**, min length **2** |

### Chat open race rule

After `openConversation(openedId)`, any async peer-key/network update must no-op unless `_activeConversationId.value == openedId`. `startChatWithUser` opens **immediately** with deterministic conversation id before Firestore `getOrCreate`.

---

## 34. UI screen inventory (sections & copy)

### OnboardingFlowScreen

| Step | Notable copy / UI |
|------|-------------------|
| Splash | `"QUANTUM MESH"` / `"OFFLINE MESH PROTOCOL"` |
| Value props | No-signal hop; every phone is a relay; quantum-resistant keys |
| Permissions | Bluetooth / Location / Notifications reason texts + grant CTAs |
| Auth | Email/password sign-up/sign-in toggle |
| Profile | Username + avatar picker (monochrome) |
| Keygen | Progress from `KeyGenProgress` |

### HomeScreen

- Header + `@username` or `"Find people by username"`
- Search field `"Search usernames…"`
- Sections: `"PEOPLE"`, `"YOUR CHATS"`
- Empty: `"No conversations yet."` / search hint
- FAB `"Find people"`; row subtitle `"Tap to message"`; preview `"No messages yet"`
- Click → `openConversation`

### ChatThreadScreen

- Subtitle `"ML-KEM-512 E2EE"`
- Transport / offline mesh banner from `transportHint`
- Peer-key warning banner + acknowledge
- Reverse LazyColumn messages; composer `"Write a message…"`
- Status suffixes: queued on mesh / delivered via mesh / Bluetooth mesh / synced cloud
- Edge-to-edge insets + IME-aware scroll
- Missing conversation: `"Conversation not found."`

### SettingsScreen

- `"SETTINGS & SECURITY"`
- LOCAL PROFILE (edit display name / Save) + Sign out
- Protocol / SECURITY STATE + disclosure from `QrngSecurityState`
- LOCAL KEYPAIR FINGERPRINT
- QUANTUM KEY MATERIAL RESERVE + Refresh ANU (`messagesRemaining`)
- BLUETOOTH MESH RELAY toggle
- Expandable crypto explainer (Kyber / ANU / CSPRNG)
- SYSTEM PERMISSIONS rows
- ABOUT `"Version 1.0.0 • Pure Monochrome Build"`

### Theme / components

- Monochrome visual language (`ui/theme`, `MonochromeAvatar`, `StatusIcon`)
- No Navigation Compose graph — `MainActivity` `when` on bootstrap/onboarding/chat/main

---

## 35. Repository method reference

### `FirebaseAuthRepository`

`currentUser`, `authState: Flow`, `signUp(email,password)`, `signIn`, `signOut`  
Errors if Auth returns null user: `"Sign-up/in succeeded but no user was returned"`. Email trimmed.

### `MessengerRepository`

| Method | Role |
|--------|------|
| `initializeApp` | Ensure profile row; generate real ML-KEM if missing/fake; seed balance 64; return profile |
| `ensureMlKemKeys` | Regenerate if invalid |
| `publishLocalPublicKey` | Push public key to Firestore |
| `completeProfileSetup` | Username/avatar + claim + keys + QRNG fetch + `isSetupComplete` |
| `cachePeerKey` | TOFU insert/update; set `keyChangedWarning` on pubkey change |
| `getCachedPeerKey` / `clearPeerKeyWarning` | TOFU helpers |
| `fetchQrngEntropyOnline` | ANU → Room |
| `evaluateSecurityState` | Map balance → `QrngSecurityState` |

### `NetworkConnectivity`

- `isOnline(context)`: active network has `INTERNET` **and** `VALIDATED`
- `observe(context)`: `callbackFlow` + `NetworkCallback` (`onAvailable`/`onLost`/`onCapabilitiesChanged`) → `distinctUntilChanged()`

---

## 36. BLE constants, GATT & mesh status events

### UUIDs & framing

| Item | Value |
|------|-------|
| Service | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` |
| Packet characteristic | `6e400002-…` WRITE \| WRITE_NO_RESPONSE |
| Identity characteristic | `6e400003-…` READ; value `"uid|fp"` |
| Advertise service data | `"$uid|$fp".take(20)` bytes; connectable; timeout 0 |
| Modes | Advertise/scan **LOW_POWER**; TX **LOW** |
| Framing | JSON UTF-8 + trailing `0x00` |
| Chunk size | **180** bytes; GATT latch timeout **8s** |
| Incoming buffer | `SharedFlow(extraBufferCapacity=64)` |
| `NearbyPeer` | deviceAddress, uid, fingerprint, lastSeenAt |

### MeshNetworkManager status events (examples)

- `"Queued encrypted packet for BLE hop"`
- `"Received BLE packet but decrypt failed"`
- `"Message delivered via Bluetooth"`
- `"Relaying encrypted hop N (ttl=T)"`

### Enqueue / relay rules

1. **Outgoing:** insert outbox `QUEUED_BLE` + seen + local cache → broadcast → mark `HOPPING`.  
2. **Recipient:** decrypt → `deliveredLocally` → **do not forward**.  
3. **Relay:** if `ttl<=1` stop; else `ttl-1`, `hopCount+1`, `originatedLocally=false`, empty `plaintextCache`, rebroadcast excluding previous sender.

### MeshRelayService constants

| Const | Value |
|-------|-------|
| Channel | `mesh_relay` / `"Bluetooth mesh relay"` / IMPORTANCE_LOW |
| Notification id | `42` |
| Title/text | `"Quantum Mesh"` / `"Bluetooth mesh relay active"` |
| Icon | `stat_sys_data_bluetooth` |
| Action | `ACTION_STOP = "com.example.mesh.STOP"` |
| Loop | every **60_000** ms → `flushOutboxToNeighbors()` |
| Sticky | `START_STICKY`; `stopSelf` on missing perms / `SecurityException` |

### Notification (messages) constants

| Item | Value |
|------|-------|
| Channel id | `messages` |
| Channel name | `"Messages"` |
| Importance | HIGH + vibration |
| Description | `"New chat message alerts"` |
| Notify id | `conversationId.hashCode()` |
| Extra | `EXTRA_CONVERSATION_ID = "conversation_id"` |
| FCM data keys | `conversationId`, `title`, `body` (+ CF: `senderId`, `type=chat_message`) |
| Defaults | title `"New message"`; body `"You received a new message"` |
| CF body truncate | 180 chars |

`IncomingMessageWatcher` suppresses: first snapshot, non-increasing `lastMessageAt`, self sender, blank text, active conversation.

---

## 37. Operational runbooks

### Deploy backend

1. `firebase use quantum-7b060`  
2. Deploy rules: `firebase deploy --only firestore:rules`  
3. Deploy indexes: `firebase deploy --only firestore:indexes`  
4. Deploy functions: `firebase deploy --only functions`  
5. Confirm Auth email/password enabled  

### Ship Android build

1. Ensure `app/google-services.json` matches project  
2. Debug: Android Studio Run / `./gradlew :app:assembleDebug`  
3. Release: set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` (alias `upload`)  
4. Install; complete onboarding; verify Firestore `users` + `usernames` docs  

### Debug slow chat / wrong chat

1. Confirm conditional local cache writes (no Room write loop)  
2. Confirm conversation-id guards on async open  
3. Clear notification intent extras after deep link  

### Debug mesh

1. BLE runtime perms granted; mesh toggle on  
2. Device offline (or forced mesh)  
3. FGS notification id 42 visible  
4. Nearby peer appears in advertise/scan  
5. Outbox status transitions `QUEUED_BLE` → `HOPPING`  

### Debug push

1. Token under `users/{uid}/fcmTokens`  
2. Remember CF currently requires `message.text` — E2EE may skip  
3. Foreground: rely on `IncomingMessageWatcher`  

---

## 38. Testing & quality tooling

| Tool | Role in project |
|------|-----------------|
| JUnit / AndroidX Test / Espresso | Unit + instrumented stubs present |
| Robolectric | JVM Android tests |
| Roborazzi | Compose screenshot tests (`GreetingScreenshotTest`) |
| Room KSP | Entity/DAO codegen |
| Secrets Gradle plugin | `.env` / `.env.example` for local secrets |
| Google Services plugin | Missing config strategy: **WARN** |

Declared but unused in runtime app paths: CameraX, DataStore, Coil, Navigation Compose, Credentials/Google ID, Accompanist Permissions, Play Services Location (catalog present; hybrid path does not depend on them).

---

## 39. Data flow cheat sheets

### Online send (one glance)

```
UI send → ViewModel (capture conversationId+recipientUid)
  → Hybrid.sendSecureMessage
    → QrngEngine.consume(16)
    → KyberEngine.encrypt
    → Room local_message_cache (SENDING)
    → Firestore messages/{id} + conversation preview
    → status SYNCED_CLOUD
  → Peer listener decrypt → local cache → UI
```

### Offline send (one glance)

```
UI send → encrypt → local cache (QUEUED_BLE)
  → mesh_outbox + seen
  → MeshRelayService FGS + BleMeshTransport broadcast
  → relays hop until recipient or ttl=0
  → recipient decrypt + cache; no forward
  → later online: flushOutboxToFirebase → SYNCED_CLOUD → stop mesh if empty
```

### Where plaintext lives

```mermaid
flowchart LR
  PT[Plaintext] -->|sender write| LMC[local_message_cache]
  PT -->|sender BLE only| OUT[mesh_outbox.plaintextCache]
  PT -->|never| FS[(Firestore)]
  PT -->|never| ADV[BLE advertise]
  CT[Ciphertext] --> FS
  CT --> BLE[BLE GATT packet JSON]
```

### Trust boundaries

```mermaid
flowchart TB
  subgraph Device_A
    PRIV_A[Private key A]
    TOFU_A[TOFU peer keys]
  end
  subgraph Cloud
    PUB[Public keys + usernames]
    ENV[Ciphertext envelopes]
  end
  subgraph Device_B
    PRIV_B[Private key B]
  end
  subgraph Relays
    HOP[Ciphertext JSON only]
  end
  PRIV_A -.->|encrypt to B pub| ENV
  ENV --> PRIV_B
  ENV --> HOP
  PUB --> TOFU_A
```

---

## Appendix A — Primary source files

| Concern | Path |
|---------|------|
| App wiring | `app/src/main/java/com/example/QuantumMeshApp.kt` |
| UI host / permissions | `app/src/main/java/com/example/MainActivity.kt` |
| Manifest | `app/src/main/AndroidManifest.xml` |
| Hybrid brain | `app/src/main/java/com/example/data/HybridMessagingController.kt` |
| Crypto | `app/src/main/java/com/example/crypto/KyberEngine.kt` |
| QRNG | `app/src/main/java/com/example/crypto/QrngEngine.kt` |
| Auth repo | `app/src/main/java/com/example/data/FirebaseAuthRepository.kt` |
| Local repo | `app/src/main/java/com/example/data/MessengerRepository.kt` |
| Connectivity | `app/src/main/java/com/example/data/NetworkConnectivity.kt` |
| Firestore chat | `app/src/main/java/com/example/data/cloud/ChatRepository.kt` |
| Directory | `app/src/main/java/com/example/data/cloud/UserDirectoryRepository.kt` |
| Models | `app/src/main/java/com/example/data/cloud/CloudModels.kt` |
| Room DB | `app/src/main/java/com/example/data/db/AppDatabase.kt` |
| DAO | `app/src/main/java/com/example/data/db/MessengerDao.kt` |
| Entities | `app/src/main/java/com/example/data/db/*Entity.kt` |
| Mesh manager | `app/src/main/java/com/example/mesh/MeshNetworkManager.kt` |
| BLE transport | `app/src/main/java/com/example/mesh/BleMeshTransport.kt` |
| Mesh FGS | `app/src/main/java/com/example/mesh/MeshRelayService.kt` |
| Packet | `app/src/main/java/com/example/mesh/MeshPacket.kt` |
| ViewModel | `app/src/main/java/com/example/ui/viewmodel/MessengerViewModel.kt` |
| Screens | `app/src/main/java/com/example/ui/screens/*.kt` |
| Notifications | `app/src/main/java/com/example/notifications/*.kt` |
| Rules | `firestore.rules` |
| Indexes | `firestore.indexes.json` |
| Functions | `functions/index.js` |
| Firebase config | `firebase.json`, `.firebaserc` |
| Versions catalog | `gradle/libs.versions.toml` |
| App Gradle | `app/build.gradle.kts` |

---

## Appendix B — Rendering diagrams in a Doc file

All diagrams above are **Mermaid** fenced blocks.

**Recommended export paths:**

1. **Notion / Confluence / GitHub** — paste Markdown; Mermaid blocks render natively or via plugin.  
2. **Google Docs** — Mermaid add-on, or [Mermaid Live Editor](https://mermaid.live) → PNG/SVG → insert images.  
3. **Pandoc / Markdown DOCX** — `mermaid-filter` / `pandoc-mermaid` so each diagram becomes an embedded image.  
4. **VS Code / Cursor** — Markdown preview with Mermaid to verify before export.

When converting to DOCX, keep this file as the single source of truth; regenerate images from the Mermaid sources rather than editing diagrams only inside Word.

---

## Appendix C — Version & identity snapshot

| Item | Value |
|------|-------|
| Product name (UI) | Quantum Mesh |
| applicationId | `com.aistudio.quantummesh.qvzkpt` |
| Kotlin namespace | `com.example` |
| versionCode / versionName | `1` / `1.0` (About string may say `1.0.0`) |
| Firebase project | `quantum-7b060` |
| Room DB | `quantum_mesh_db` v4 |
| Prefs | `quantum_mesh_prefs` |
| Message channel | `messages` |
| Mesh channel | `mesh_relay` (notif id `42`) |
| Crypto alg string | `ML-KEM-512+AES-256-GCM` |
| HKDF info | `quantummesh-msg-v1` |

---

*End of QuantumMesh architecture document.*
