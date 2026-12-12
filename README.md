# CYBERAI Guardian — Android

Native Android client for the OpenClaw **CYBERAI** stack. Not a chat shell: a mission
surface with a **visible, lip-synced live avatar**, a specialist fleet roster, approval
gates, and a live evidence trail — all served by the local Guardian server, which is
bridged to the real OpenClaw Gateway.

Benchmark: Meta Muse (`com.facebook.aura` 19.0.0.18.147, statically reverse-engineered).
This app is designed to out-class it: Muse shows a chat and an approval modal; Guardian
shows **mission outcomes, pipeline telemetry, an avatar wired to the real agent answer,
and a first-class evidence trail**.

---

## What's inside

| Path | Purpose |
|---|---|
| `src/com/cyberai/guardian/MainActivity.java` | 6-tab app: Mission, Avatar, Fleet, Circle, Evidence, Gates |
| `src/com/cyberai/guardian/AvatarView.java` | Canvas-drawn live avatar — breathing, blinking, gaze tracking, lip-sync from the spoken WAV envelope, state ring |
| `src/com/cyberai/guardian/ScreenShareService.java` | Foreground service for Circle Room screen sharing |
| `design/DAVINCI_DESIGN_SPEC.md` | The design system: maroon + champagne palette, avatar geometry, type/spacing, motion, screen specs |
| `scripts/build-apk.sh` | Gradle-free build pipeline (`aapt2` → `javac` → `d8` → `zipalign` → `apksigner`) |
| `AndroidManifest.xml`, `res/` | Manifest, theme, network security config, launcher icon |

## Design language

Maroon + champagne premium identity (per the owner's brief, spec in `design/`):

```
maroon_deep  #3B0A1C    maroon_mid   #6B0F2A    maroon_bright #A31338
maroon_glow  #E23B5E    champagne    #E8CFA0    rose_gold    #D9A08C
app_bg       #0A0710    panel_bg     #120C1A    card_bg      #1A1124
text_primary #F5EEF6    text_secondary #C3B2C9  text_tertiary #8A7A92
```

Avatar palette: skin `#E8C3AE`, iris `#5B1E3C`, iris rim `#E23B5E`, lips `#8E2740`,
hair `#241229`, rim light `#E8CFA0`.

## Build

The host has Gradle 4.10.3 (too old for modern AGP), so the build is a direct SDK
pipeline. Requirements: JDK 17+, Android SDK platform 35, build-tools 35.0.0.

```bash
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
bash scripts/build-apk.sh
```

Output: `CYBERAI-Guardian.apk` (signed, zipaligned, minSdk 29 / targetSdk 35).

Signing key is created on first run at `keystore/guardian-debug.jks`
(pass `CYBERAI_KEY_PASS` to override the default). **The keystore is not committed.**

## Install on your phone

Prebuilt, signed release APK:

**https://github.com/seriessidd-eng/cyberai-guardian-android/releases/download/v1.0.0/CYBERAI-Guardian.apk**

Current build: `9050f20dca64b5453003093f270413521144b6c03c14a93d5773c55b1b9fce48`
(`com.cyberai.guardian`, versionName 1.0.0, versionCode 1, minSdk 29 / targetSdk 35).
The release asset for `v1.0.0` serves this exact build.

Sideload it, then on first launch tap **Connect** and enter:

- **Server URL** — `http://127.0.0.1:4180` if you set up the adb reverse below, else
  `http://192.168.100.44:4180` (the host's LAN address; change it if the host IP changes)
- **Access token** — the value in `projects/cyberai-guardian-prototype/.run/access-token.txt`
  on the host (mode 0600)

The phone and host must be on the same network. The token is stored in app-private
`SharedPreferences` and is never embedded in the APK or the repo.

### Recommended: adb reverse (needed for camera + mic)

Chromium only exposes `getUserMedia` on a **secure context**. `http://localhost` and
`http://127.0.0.1` qualify; a plain LAN IP does not, so a phone loading the room
directly over `http://192.168.100.44:4180` can join but cannot open the camera.

```bash
adb reverse tcp:4180 tcp:4180    # Guardian server
adb reverse tcp:7880 tcp:7880    # LiveKit signalling + media
```

With both reverses in place, the app probes `http://127.0.0.1:4180` first and falls
back to the LAN address automatically (see `resolveAndConnect()` in `MainActivity.java`).
The LiveKit URL is derived from the request host, so the phone connects over
`ws://127.0.0.1:7880` — through the reverse — instead of a loopback address that
points at the phone itself.

## Connect to the Guardian server

The app talks to the Guardian server (which bridges to the OpenClaw Gateway). It never
embeds a secret: on first launch a **Connect** sheet asks for the server URL and the
access token, both stored in app-private `SharedPreferences`.

```bash
cd ../cyberai-guardian-prototype
scripts/run-server.sh start    # detached; survives OpenClaw Gateway restarts
scripts/run-server.sh status
scripts/run-server.sh stop
```

The server writes its access token to `.run/access-token.txt` (mode 0600).
All `/api/*` routes except `/api/ping` require `X-Guardian-Token` or
`Authorization: Bearer <token>`; a missing token yields **401**.

Default phone-reachable URL: `http://192.168.100.44:4180` (host LAN address).

## Screens

- **Mission** — one-sentence goal → routed to a specialist agent → live phase telemetry
  (`preparing_workspace → starting_model → speaking`) → result attached to the run and
  persisted server-side.
- **Avatar** — the Canvas avatar. `Speak latest reply` / `Ask & Speak` fetch a WAV from
  the Guardian TTS endpoint and drive the mouth from its loudness envelope. The
  envelope is played on a **wall clock**, not gated on the audio device, so the mouth
  animates even with no audio route (headless emulator, muted media). The caption
  reads `LIVE AVATAR · idle | speaking | thinking | listening | awaiting approval`.
- **Fleet** — every OpenClaw agent with model, fallbacks and workspace; one-tap Dispatch.
- **Circle** — the real LiveKit room surface (multi-party video/mic) plus the
  screen-share foreground service. The room page is served by the Guardian host and
  rendered in a WebView with the token injected into `localStorage` at runtime.
  Verified on-device: the phone joins `cyberai-circle`, publishes its mic track, and
  subscribes to a second peer's camera + mic (two tiles side by side, remote video
  playing at 320x180). If the device exposes no camera, the room degrades to
  mic-only and then to receive-only instead of dropping the participant.
  **ROOM STATE** below the room shows the live roster from
  `/api/circle/participants` (identity, connection state, published media),
  refreshed every 5 seconds.
- **Evidence** — live Gateway audit rows (sequence, kind, action, agent, tool).
- **Gates** — pending approvals with Approve / Deny.

## Zero-mock policy

If the Gateway or server is down, the app surfaces the real error
(`offline: <error>`). It never fabricates missions, agents, approvals or evidence.

## Known gaps

- The Circle Room now carries real multi-party media over LiveKit (verified
  phone + browser peer). Still open: the **Android native SDK** client (the app uses
  the WebView + LiveKit Web client route because Kotlin/Gradle are unavailable on the
  host), TURN/STUN for phones outside the LAN, and per-participant mute/camera state
  reconciliation in the tile badges.
- MediaProjection consent is currently foreground-service only; the projection surface
  is not yet streamed to peers.
- The avatar renders a stylised face, not a photoreal or LiveTalking-driven human.

## License

Prototype — MIT.
