# QuantumMesh — Product Feature Roadmap & Capability Inventory

**Document type:** Feature roadmap + current-capability inventory  
**Product:** QuantumMesh (Quantum Message)  
**Platform:** Android (Jetpack Compose) + Firebase  
**Application ID:** `com.aistudio.quantummesh.qvzkpt`  
**Firebase project:** `quantum-7b060`  
**Date:** October 2026  
**Audience:** Product / design / engineering handoff (Claude Cloud → polished deck/doc)

This file lists **everything the app currently includes** (UI, frontend logic, backend, crypto, mesh, notifications) and a **phased roadmap** of what is shipped, experimental, or planned. Diagrams are Mermaid so Claude Cloud / Doc pipelines can render them as images.

---

## How to use this with Claude Cloud

1. Upload this file + optionally `ARCHITECTURE.md` and `FUNCTIONAL_SPECIFICATION.docx`.  
2. Ask Claude to produce a visual roadmap document with rendered diagrams, swimlanes, and status badges.  
3. Keep Mermaid blocks intact — they are the diagram sources.

---

## 1. Product one-liner

QuantumMesh is a **1:1 end-to-end encrypted Android messenger** that:

- Encrypts on-device with **ML-KEM-512 + AES-256-GCM** (optional **ANU QRNG** salt)
- Syncs **ciphertext** via **Firebase** when online
- Optionally hops **encrypted** packets over **Bluetooth mesh** when offline (experimental, OFF by default)
- Keeps **private keys + plaintext** only on the device

**Not in product:** Superior Admin / Super Admin console, group chats, calls, media, iOS.

---

## 2. Master roadmap diagram (primary)

```mermaid
timeline
  title QuantumMesh feature roadmap
  section Phase 0 — Foundation
    Auth + onboarding : Email/password Firebase Auth
    Profile + username : Unique usernames + avatars
    ML-KEM keygen : On-device keypair + fingerprint
  section Phase 1 — Cloud messenger
    1:1 encrypted chat : Firestore envelopes
    User search : Username directory
    Local cache : Offline read of history
    Receipts : Sending → Sent → Delivered → Seen
    Notifications : FCM + in-process watcher
  section Phase 2 — Quantum entropy
    ANU QRNG fetch : Online entropy refill
    Entropy reserve UI : Full / Low / Classical fallback
    HKDF salt mix : QRNG into message keys
  section Phase 3 — Hybrid offline
    Mesh toggle : Experimental BLE ON/OFF
    Store-and-forward : TTL hops + dedup
    Pending cloud queue : Offline send without mesh
  section Phase 4 — Harden (next)
    Fix E2EE push CF : Non-plaintext FCM body
    Mesh reliability : Stable multi-device hops
    Key verify UX : QR / safety numbers
  section Phase 5 — Future research
    ML-KEM-768 upgrade : Stronger parameter set
    ML-DSA auth : Post-quantum signatures
    Forward secrecy : Ratchet adapted for mesh
```

---

## 3. Capability map (what exists today)

```mermaid
flowchart TB
  subgraph Frontend_UI["Frontend — Compose UI"]
    ONB[Onboarding flow]
    HOME[Home / search / chats]
    CHAT[Chat thread + receipts]
    SET[Settings & security]
  end

  subgraph Frontend_Logic["Frontend — App logic"]
    VM[MessengerViewModel]
    HYB[HybridMessagingController]
    NET[NetworkConnectivity]
    TOFU[Peer key TOFU]
  end

  subgraph Crypto["Crypto layer"]
    KEM[ML-KEM-512 KyberEngine]
    AES[AES-256-GCM]
    QRNG[QrngEngine ANU]
  end

  subgraph Local["On-device backend"]
    ROOM[(Room DB v4)]
    PREFS[SharedPreferences]
    FGS[MeshRelayService FGS]
  end

  subgraph Cloud["Cloud backend"]
    AUTH[Firebase Auth]
    FS[(Firestore)]
    CF[Cloud Function notify]
    FCM[FCM]
  end

  subgraph Mesh["BLE mesh experimental"]
    GATT[BleMeshTransport]
    MGR[MeshNetworkManager]
  end

  ONB --> VM
  HOME --> VM
  CHAT --> VM
  SET --> VM
  VM --> HYB
  HYB --> KEM --> AES
  HYB --> QRNG
  HYB --> ROOM
  HYB --> FS
  HYB --> MGR
  MGR --> GATT
  MGR --> FGS
  AUTH --> VM
  FS --> CF --> FCM
  NET --> HYB
  TOFU --> ROOM
```

---

## 4. Feature inventory by layer

### 4.1 Frontend — UI screens (shipped)

| Screen / area | Features included now |
|---------------|------------------------|
| **Splash** | Brand splash, timed advance |
| **Value props** | 3 educational slides (offline hop, relay, PQ keys) |
| **Permissions** | Bluetooth, Location, Notifications request UIs |
| **Auth** | Sign up / sign in toggle, email + password, validation errors |
| **Profile setup** | Username, display name, monochrome avatar picker (0–4) |
| **Key generation** | Progress UI while claiming username + generating ML-KEM + QRNG prefetch |
| **Home** | Conversation list, username search, PEOPLE / YOUR CHATS sections, FAB find people |
| **Chat thread** | Message bubbles, E2EE badge, transport hint, peer-key warning, composer, IME/insets-safe layout |
| **Receipt ticks** | Clock → ✓ → ✓✓ grey → ✓✓ accent (Sending / Sent / Delivered / Seen) |
| **Settings** | Local profile edit, sign out, security state, fingerprint, QRNG reserve + refresh, mesh toggle, crypto explainer, permission rows, about |
| **Theme** | Monochrome Material 3 theme, avatars, status icons |
| **Navigation** | State-driven (no NavHost): bootstrap → onboarding → home/settings ↔ chat |

**UI intentionally not included:** admin panels, group UI, media pickers, call screens, story/status, dark-mode product variants beyond theme tokens.

### 4.2 Frontend — ViewModel / client logic (shipped)

| Capability | What it does |
|------------|--------------|
| Bootstrap & routing | Resolve signed-in + setup-complete → Home; else AUTH / PROFILE / SPLASH |
| Auth flows | Sign up, sign in, sign out, ignore-auth bounce window |
| Permission grants | Track BT / location / notifications |
| Key generation pipeline | Claim username → ML-KEM keys → publish public key → QRNG fetch |
| User search | Debounced 300ms, min 2 chars |
| Start / open chat | Optimistic open with deterministic conversation id; race-guarded async peer-key updates |
| Send message | Resolve peer key (TOFU / network) → hybrid send; UI hints by transport |
| Mark seen | When chat open, upgrade inbound receipts to SEEN |
| Mesh toggle | Enable/disable experimental BLE; status toasts |
| QRNG refresh | Manual ANU fetch from Settings |
| Profile name update | Re-claim / update directory fields |

### 4.3 Crypto & security logic (shipped)

| Feature | Status | Notes |
|---------|--------|-------|
| ML-KEM-512 keypair | ✅ | Bouncy Castle PQC |
| Per-message encapsulate + AES-GCM | ✅ | Alg label `ML-KEM-512+AES-256-GCM` |
| HKDF info `quantummesh-msg-v1` | ✅ | Optional QRNG bytes in IKM |
| Fingerprint `MLKEM512:XXXX:XXXX:XXXX` | ✅ | SHA-256 of public key |
| TOFU peer key cache + change warning | ✅ | Room `peer_keys` |
| Reject fake `kyber512_pub_*` keys | ✅ | |
| Private key never uploaded | ✅ | Room only |
| Plaintext never in Firestore (E2EE path) | ✅ | Preview = `"Encrypted message"` |
| Honest QRNG vs PQ disclosure | ✅ | Settings explainer |

### 4.4 Local / on-device “backend” (shipped)

| Store / service | Role |
|-----------------|------|
| Room `quantum_mesh_db` v4 | Profile, peer keys, entropy, conversations, message cache, mesh outbox/seen |
| SharedPreferences `quantum_mesh_prefs` | Mesh toggle, onboarding intro flag |
| `NetworkConnectivity` | Online = INTERNET + VALIDATED |
| `HybridMessagingController` | Encrypt, choose transport, cache, observe merge, flush |
| `MeshRelayService` | Foreground service for BLE (only when mesh ON) |

### 4.5 Cloud backend (shipped)

| Component | Features |
|-----------|----------|
| **Firebase Auth** | Email/password only |
| **Firestore `users`** | Profile + public ML-KEM key + fingerprint |
| **Firestore `usernames`** | Uniqueness map |
| **Firestore `conversations`** | 1:1 metadata, participants, last message preview |
| **Firestore `messages`** | Ciphertext envelopes + `deliveryStatus` receipts |
| **Firestore `fcmTokens`** | Per-device push tokens |
| **Security rules** | Participant-only access; messages create-only except receipt updates |
| **Indexes** | Conversations by participant + lastMessageAt |
| **Cloud Function `notifyOnNewMessage`** | FCM on new message (gap: currently expects `text` field) |

### 4.6 BLE mesh (experimental — shipped behind toggle)

| Feature | Status |
|---------|--------|
| Settings toggle (default OFF) | ✅ |
| GATT advertise / scan / write | ✅ Low power modes |
| Multi-hop TTL (default 5) | ✅ |
| Seen-id dedup | ✅ |
| Ciphertext-only relay | ✅ |
| Flush to Firebase when online | ✅ |
| Auto-start on BLE permission | ❌ Removed (was battery/slow-chat issue) |

---

## 5. End-to-end feature flow (current)

```mermaid
sequenceDiagram
  actor U as User
  participant UI as Compose UI
  participant VM as ViewModel
  participant HY as HybridController
  participant CR as Crypto
  participant L as Room
  participant C as Firestore

  U->>UI: Send message
  UI->>VM: sendMessage
  VM->>HY: sendSecureMessage
  HY->>L: Insert bubble SENDING (optimistic)
  L-->>UI: Message appears immediately
  HY->>CR: ML-KEM + AES (+ QRNG salt?)
  alt Online
    HY->>C: Write ciphertext envelope
    HY->>L: Status SENT
    C-->>HY: Recipient decrypts elsewhere
    Note over C: DELIVERED / SEEN receipts
  else Offline mesh OFF
    HY->>L: Queue PENDING_CLOUD
  else Offline mesh ON
    HY->>L: Queue BLE outbox + hop
  end
```

---

## 6. Roadmap phases (detailed)

### Phase 0 — Foundation ✅ Done

- [x] Splash + value props + permissions  
- [x] Firebase email/password auth  
- [x] Username claim + avatar  
- [x] On-device ML-KEM-512 key generation & publish public key  
- [x] Local profile persistence (Room)

### Phase 1 — Cloud E2EE messenger ✅ Done

- [x] Username search & start 1:1 chat  
- [x] Optimistic chat open (deterministic conversation ids)  
- [x] Encrypt-before-send cloud path  
- [x] Firestore listeners for conversations & messages  
- [x] Local plaintext cache for offline **read**  
- [x] Delivery ticks (Sending / Sent / Delivered / Seen)  
- [x] Peer key TOFU warnings  
- [x] Notifications + deep link into chat  
- [x] Wrong-chat race guards  

### Phase 2 — Quantum entropy UX ✅ Done

- [x] ANU QRNG online fetch  
- [x] Local entropy reserve consume-per-message  
- [x] Security state labels (Full / Low / Classical)  
- [x] Settings refresh + honest disclosure  

### Phase 3 — Hybrid offline ✅ Done (mesh experimental)

- [x] Mesh master toggle (OFF by default)  
- [x] Firebase-only path when mesh OFF (fast path)  
- [x] PENDING_CLOUD offline queue without BLE  
- [x] BLE store-and-forward when mesh ON  
- [x] Stop BLE/FGS when online & idle  
- [x] Offline chat open from local cache  

### Phase 4 — Production harden 🔄 Next

| Item | Why | Suggested owner |
|------|-----|-----------------|
| Fix Cloud Function for E2EE push | CF skips messages without `text` | Backend |
| Paginate / limit message listeners | Large threads + Firestore cost | Mobile + Backend |
| Room migration strategy | Destructive wipe on schema bump | Mobile |
| Fingerprint verify UX (QR / short code) | TOFU usability | Mobile + Design |
| Mesh soak testing (3+ devices) | Hop reliability / battery | QA + Mobile |
| Export / compliance notes | Mass-market crypto shipping | Product / Legal |
| Crashlytics / analytics (privacy-safe) | Production ops | Mobile |

### Phase 5 — Research / future 🧪 Later

| Item | Notes |
|------|-------|
| Upgrade to ML-KEM-768 | Align with IETF “medium” messaging guidance |
| Add ML-DSA signatures | Close authentication gap (KEM ≠ identity proof) |
| Forward secrecy / PQ ratchet | Must reconcile with deferred BLE delivery |
| Groups / media / voice | Explicitly out of current FSD |
| iOS client | Not started |
| Superior Admin | **Permanently out of scope for this product** |

---

## 7. Frontend vs backend responsibility matrix

| Concern | Frontend (app) | Backend (Firebase) |
|---------|----------------|--------------------|
| UI screens & navigation | ✅ Owns | — |
| Validation (password, username format) | ✅ | Rules also enforce |
| Encryption / decryption | ✅ On device | Never sees plaintext |
| Private keys | ✅ Room | ❌ Never |
| Public keys & usernames | Reads/writes | Stores + uniqueness |
| Message ciphertext | Creates | Stores + rules |
| Receipts DELIVERED/SEEN | Triggers updates | Rules allow recipient update |
| Push tokens | Registers | Stores under user |
| Push send | — | Cloud Function + FCM |
| Mesh radio / FGS | ✅ Device | — |
| QRNG fetch | ✅ Calls ANU | — |
| Admin / moderation UI | ❌ Not present | ❌ Not present |

---

## 8. UI surface checklist (for designers / Claude Cloud)

```mermaid
mindmap
  root((QuantumMesh UI))
    Onboarding
      Splash
      Value props x3
      Permissions
      Auth
      Profile
      Keygen progress
    Main
      Home chats
      Username search
      Settings tab
    Chat
      Header peer + E2EE
      Transport banner
      Peer key warning
      Bubbles + ticks
      Composer
    Settings
      Profile edit
      Security state
      Fingerprint
      QRNG reserve
      Mesh toggle
      Explainer
      Permissions list
```

---

## 9. Status legend for Claude Cloud rendering

| Badge | Meaning |
|-------|---------|
| ✅ Shipped | In current Android build |
| 🧪 Experimental | Shipped but behind toggle / not production-hardened |
| 🔄 Next | Planned harden / fix |
| 🧪 Later | Research / future product |
| ❌ Out of scope | Will not include (e.g. Superior Admin) |

---

## 10. Suggested Claude Cloud prompt

> Using `ROADMAP.md` (and optionally `ARCHITECTURE.md`), create a polished product roadmap document with:  
> 1) cover page,  
> 2) rendered diagrams from every Mermaid block,  
> 3) feature tables with status badges,  
> 4) phase swimlane (Done / Next / Later),  
> 5) Frontend vs Backend matrix,  
> 6) explicit “Out of scope: Superior Admin”.  
> Keep technical claims faithful to the source; do not invent features.

---

## 11. Related source files

| Area | Path |
|------|------|
| Architecture deep dive | `ARCHITECTURE.md` |
| Functional requirements | `FUNCTIONAL_SPECIFICATION.docx` |
| UI screens | `app/src/main/java/com/example/ui/screens/` |
| ViewModel | `.../ui/viewmodel/MessengerViewModel.kt` |
| Hybrid logic | `.../data/HybridMessagingController.kt` |
| Crypto | `.../crypto/KyberEngine.kt`, `QrngEngine.kt` |
| Cloud | `.../data/cloud/`, `firestore.rules`, `functions/index.js` |
| Mesh | `.../mesh/` |

---

*End of QuantumMesh roadmap inventory — suitable for Claude Cloud document generation.*
