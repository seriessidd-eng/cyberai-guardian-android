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

Current build: `d064baf219bd1a6edb5aa9f2bd08ebf04f36710a3b074c5c1e061fc81a780419`
(`com.cyberai.guardian`, versionName 1.0.0, versionCode 1, minSdk 29 / targetSdk 35).

Sideload it, then on first launch tap **Connect** and enter:

- **Server URL** — `http://192.168.100.44:4180` (the host's LAN address; change it if
  the host IP changes)
- **Access token** — the value in `projects/cyberai-guardian-prototype/.run/access-token.txt`
  on the host (mode 0600)

The phone and host must be on the same network. The token is stored in app-private
`SharedPreferences` and is never embedded in the APK or the repo.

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
- **Circle** — multi-party room surface + screen-share foreground service.
- **Evidence** — live Gateway audit rows (sequence, kind, action, agent, tool).
- **Gates** — pending approvals with Approve / Deny.

## Zero-mock policy

If the Gateway or server is down, the app surfaces the real error
(`offline: <error>`). It never fabricates missions, agents, approvals or evidence.

## Known gaps

- Circle Room is a room surface + local screen-share service; real multi-party media
  still needs the LiveKit/Pipecat signalling layer.
- MediaProjection consent is currently foreground-service only; the projection surface
  is not yet streamed to peers.
- The avatar renders a stylised face, not a photoreal or LiveTalking-driven human.

## License

Prototype — MIT.
