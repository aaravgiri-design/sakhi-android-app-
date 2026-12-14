# SAKHI — Android companion app for the SAKHI safety ring

SAKHI pairs with a safety ring over Bluetooth Low Energy. When the wearer presses
and holds the ring's SOS button, the ring notifies the app; SAKHI saves the event,
posts a local notification, and helps the wearer contact their emergency contacts
with a location link.

**SAKHI is a companion app, not an emergency service.** It never claims that an
alert is guaranteed to reach anyone, it never sends an SMS by itself, and every
notification and message says so.

---

## What is in V1

| Screen | Contents |
| --- | --- |
| **Dashboard** | Ring connection state (Not paired / Scanning / Connecting / Connected / Disconnected / Reconnecting), battery with an honest `--` when no value has been received, low/critical battery banners (≤20 % / ≤10 %), Connect/Disconnect, a "No active SOS" card that becomes a prominent SOS card with the arrival time, demo banner |
| **Pairing** | Scan filtered by the SAKHI service UUID or the `SAKHI-RING` name prefix, signal strength, tap to connect, saved ring, Forget ring |
| **Contacts** | Add / edit / delete, max 5, "receives SOS location messages" checkbox |
| **History** | Newest-first SOS list (arrival time, sequence, battery, ring uptime, user state), event detail with the prepared message, clear history with confirmation |
| **Settings** | Firmware protocol version, live battery, emergency number (default 112), name, demo mode, notification test, battery-optimisation link, privacy notice, delete all data, rejected-packet diagnostics |

Not in V1, on purpose: no backend, accounts, login, automatic SMS, fall
detection, heart rate, multiple rings, in-app map, analytics.

---

## Architecture

```
UI (Compose screens)
      │  state + intents only
      ▼
SakhiViewModel ────────────────────────────► RingRuntime (process-wide)
                                                    │
              ┌─────────────────────────────────────┼──────────────────────┐
              ▼                                     ▼                      ▼
      RingAdapterHolder                   SosIntake pipeline        SakhiRepository
              │                          (validate → dedup →      (SQLite + prefs,
    ┌─────────┴─────────┐                  save → notify → ack)     local only)
    ▼                   ▼                         │
RealRingAdapter   DemoRingAdapter                 ▼
 (BLE, default)   (demo mode only)         SakhiNotifications
      ▲
      │ held open by
RingConnectionService (foreground, type connectedDevice)

LocationProvider ──► SosMessageBuilder ──► SosMessenger (SMS composer intent)
```

* **UI never touches `android.bluetooth`.** Screens go through the `RingAdapter`
  interface (`startScan`, `stopScan`, `connect(address)`, `disconnect`,
  `getBatteryLevel`, `subscribeToSos`, `sendAck(sequence)`, status callback).
* **The connection belongs to the process, not to the screen.** `RingRuntime`
  owns the adapter, the SOS pipeline and the repository, and
  `RingConnectionService` (foreground, type `connectedDevice`) keeps the process
  alive while a real ring is in use. Destroying the activity no longer tears down
  BLE, so an SOS still gets validated, saved, notified and acked with no UI
  attached; a sticky service restart reconnects the saved ring.
* `RingAdapterHolder` is itself a `RingAdapter`. Switching demo mode releases the
  previous adapter, so the BLE stack is never left running behind demo data, and
  the demo adapter cannot exist unless the user turned demo mode on.
* `RingProtocol`, `SosCodec`, `SosIntake`, `ReconnectPolicy` and
  `SosMessageBuilder` are pure Kotlin with no Android imports, and are covered by
  JVM unit tests.
* Simulated events are stored with a `simulated` flag. They are listed in History
  only while demo mode is on and always carry a SIMULATED marker, so real mode
  never shows an event that did not come from the ring. A real active SOS stays
  visible in either mode.

### SOS pipeline (exact order)

1. Validate length, type, protocol version and XOR checksum.
2. If the sequence number already exists, re-send the ack and stop — no duplicate
   alert. (The database also has a `UNIQUE` index on `sequence`.)
3. Save with the phone's arrival time.
4. UI shows a full-screen SOS state (and the Dashboard SOS card, plus an SOS strip
   on the other tabs).
5. Local notification, title **“SAKHI SOS received”**, on the `sakhi_sos` channel
   at `IMPORTANCE_HIGH`.
6. Write the 4-byte little-endian sequence to the Ack characteristic (write
   without response). History records “written”, never “delivered”, because the
   ring does not confirm.

Rejected packets (wrong length/type/version/checksum) go to an in-memory debug
list shown only under Settings → Diagnostics. They are never displayed as SOS
events.

### Reconnection

Unexpected drops → `Reconnecting`, then retries at **2 s, 5 s, 10 s, 30 s, then
every 60 s**. On reconnect the app re-subscribes to SOS, status and battery
notifications, then reads the current Ring Status. A manual Disconnect stops the
loop. A phone or ring that does not expose the SAKHI service is abandoned instead
of retried forever.

---

## BLE contract (implemented exactly)

| Item | Value |
| --- | --- |
| SAKHI service (scan filter) | `5A4B0001-0000-4000-8000-00000000F001` |
| Scan fallback | advertised name starts with `SAKHI-RING` |
| Ring Status | `5A4B0001-0000-4000-8000-00000000F002` — read + notify. Byte 0 = protocol version (must be `0x01`). Byte 1 flags: bit 0 SOS active, bit 1 charging, bit 2 low battery |
| SOS Event | `5A4B0001-0000-4000-8000-00000000F003` — notify only, 12 bytes |
| Ack | `5A4B0001-0000-4000-8000-00000000F004` — write without response, 4-byte LE sequence |
| Battery | standard Battery Service `0x180F` / characteristic `0x2A19`, uint8 0–100 |

SOS payload:

```
byte 0      type (0x01 = SOS)
byte 1      protocol version (0x01)
bytes 2-5   sequence, uint32 little-endian
bytes 6-9   ring uptime ms, uint32 little-endian
byte 10     battery percent
byte 11     XOR of bytes 0-10
```

Battery: notifications are used when the characteristic supports them;
otherwise an initial read plus a read every 60 s while connected. An SOS battery
byte outside 0–100 is stored as unknown (`--`), never clamped into a made-up
number. Disconnecting clears the battery reading instead of showing a stale one,
and reopening the app never resurrects a previous value.

---

## Permissions

* Android 12+: `BLUETOOTH_SCAN` (declared `neverForLocation`) and
  `BLUETOOTH_CONNECT`.
* Android 11 and earlier: `BLUETOOTH`, `BLUETOOTH_ADMIN` and
  `ACCESS_FINE_LOCATION` (the platform requires location for BLE scan results).
* `ACCESS_FINE_LOCATION` for the location feature, requested the first time the
  user taps “Send my location” (and, before Android 12, also at scan time because
  the platform gates scan results on it).
* `POST_NOTIFICATIONS` on Android 13+, with an explanation dialog before the
  system prompt.
* `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_CONNECTED_DEVICE` for the
  connection service described below. No background location, no `SEND_SMS`, no
  `CALL_PHONE`, no exact alarms.

### The connection service

While a real ring is in use, `RingConnectionService` runs in the foreground with a
silent, ongoing notification that reports the connection state ("Connected · ring
battery 82 %") and offers a **Disconnect** action. It is started only while the
app is visible (Android 12+ forbids background starts) and stopped on manual
disconnect, Forget ring, demo mode, or Delete all data. Demo mode never holds it,
so no BLE connection ever runs behind simulated data.

Every elevated feature degrades to an explanatory card with a link to the
relevant system-settings page. Permission denial never crashes or re-prompts in a
loop; BLE calls are guarded by permission checks and `SecurityException` handling.

---

## Privacy

* Contacts, SOS history, settings and the paired ring address live in the app's
  private storage (SQLite + SharedPreferences) on this phone.
* No server, no accounts, no sync, no analytics. Android backup and
  device-transfer are disabled for this app.
* The prepared message text, recipients and fix age are stored with the SOS event
  so the user can see exactly what was prepared. It is recorded as *prepared*,
  never as *delivered*.
* Settings → Delete all data removes contacts, history, settings and the paired
  ring, and turns demo mode off.

---

## Build and test

Requirements: JDK 17, Android SDK platform 34, build-tools 34.0.0.

```bash
# point Gradle at your SDK (local.properties is git-ignored)
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

./gradlew :app:assembleDebug          # APK at app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest      # protocol, dedup, message and backoff tests
```

### Verification performed

* `:app:assembleDebug` → **BUILD SUCCESSFUL**, `app-debug.apk` produced (~9.9 MB).
* `:app:testDebugUnitTest` → **24 tests, 0 failures, 0 errors**:
  * `SosCodecTest` — round-trip, little-endian fields, wrong length/type/version,
    checksum mismatch, out-of-range battery, ack payload, Ring Status flags.
  * `SosIntakeTest` — one history row for a repeated sequence, ack re-sent on
    duplicates, rejected packets logged and not stored, ack flag only when
    written, simulated flag preserved.
  * `SosMessageBuilderTest` — the exact message text, name optional, older-fix
    marker, no-location wording, locale-independent map link.
  * `ReconnectPolicyTest` — 2/5/10/30/60 s schedule.
* `:app:lintDebug` → **0 errors**.
* Merged APK manifest inspected with `aapt`: `BLUETOOTH`, `BLUETOOTH_ADMIN`
  (maxSdk 30), `BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`,
  `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `POST_NOTIFICATIONS`,
  `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, plus the
  `connectedDevice` service; no `SEND_SMS`, no background location, no exact
  alarms.

### Not verified in this environment

There is no Android device or emulator here, so the following still need a real
phone plus the ring:

* BLE scan/connect/subscribe against the actual firmware, and the reconnect loop.
* Foreground-service survival across screen-off, task removal and process death
  (`adb shell dumpsys activity services com.sakhi.app`).
* Notification appearance and the SMS composer hand-off.
* Visual review of the UI and animations.

---

## Honest limitations

These are real constraints of V1, not bugs:

1. **No hardware was available while building this.** The protocol and the SOS
   pipeline are unit tested and the app compiles, but BLE behaviour against the
   real ring still needs verification on a physical phone.
2. **Background reliability is improved, not absolute.** A foreground service of
   type `connectedDevice` now holds the connection with the screen off, and a
   sticky restart reconnects the saved ring if Android recreates the process. OEM
   battery managers can still kill it, and a denied notification permission hides
   its notification. The onboarding warning and the battery-optimisation link
   remain for that reason, and nothing in the UI claims guaranteed delivery.
3. **Ack has no delivery confirmation.** Write-without-response cannot tell the
   app whether the ring received the ack; history says “written”.
4. **Multiple SMS recipients depend on the messaging app.** `smsto:` with a
   comma-separated list is handed to the user's default SMS app, which may prefill
   only the first number. SAKHI cannot control that, and deliberately does not
   request `SEND_SMS`.
5. **Demo mode is labelled everywhere** (badge in the top bar on every screen,
   banner on the Dashboard, notices on Pairing), and its simulated SOS is only
   produced by the Settings button.
