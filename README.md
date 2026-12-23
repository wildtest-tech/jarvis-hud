# JARVIS HUD

An original, from-scratch Android assistant with an Iron-Man-style HUD.
Every visual (including the animated arc reactor) is drawn in code — no
assets or code were copied from any existing app.

![JARVIS HUD](docs/weather.png)

## Features

**HUD**
- Animated arc-reactor: rotating segmented rings, counter-spinning inner
  arcs, pulsing glowing core, lightning emblem (pure `Canvas` drawing)
- Live clock, date line, battery %, network type and system status cells
- Time-aware greeting ("Good afternoon, sir.")

**Brains**
- **Cloud AI** — any OpenAI-compatible endpoint (OpenAI, OpenRouter,
  Groq, LM Studio, Ollama…). One-tap free preset included
  (Pollinations.ai, keyless, ~1 reply / 45 s)
- **Offline local brain** — greetings, time, date, battery, system
  status, arithmetic, jokes; used automatically when no API key is set
- Conversation history is kept in memory (last 30 turns) and live
  device status is injected into every cloud request

**Device powers**
- `send sms to John saying hello` — resolves the contact and sends
- `set alarm for 7:30 am`
- `torch on` / `flashlight off`
- `volume up` / `volume down` / `volume mute`
- `open youtube` — launches any installed app; the verb can appear
  anywhere ("please open the gallery") and spoken aliases are
  understood (`yt`, `wa`, `ig`, `fb`, `tg`, `cam`…)
- `list apps` — shows everything JARVIS can open (with count)
- `find whatsapp` — dry-run lookup: reports the exact app and package
  it would launch, without opening it
- `open wifi/bluetooth/sound/display settings`
- `make a note saying call the plumber` — writes it into your notes app
- `type hello` — types into the text field on screen (screen agent)
- `search google for electric cars` / `open google and search the weather`
- `take photo` — captures and saves to `Pictures/JARVIS`
- `what is the weather in kuala lumpur` — live conditions via wttr.in
- Microphone button for voice input (Android speech recognition)
- Spoken replies (text-to-speech), toggle in CFG
- Voice picker (every English voice on your phone), pitch/speed sliders and a TEST VOICE button in CFG

**Notifications** (screenshot below)

![notification reader](docs/notifications.png)

- `read notifications` / `what did I miss` — latest alerts with ages
- `read all notifications` — up to 20
- `clear notifications` — dismisses them all
- Needs notification access (one-tap button in CFG)

**Always-on voice wake word**
- A background listener keeps the mic ready: say **"Jarvis, ..."** and
  the HUD opens and runs the command (or opens the mic if you said
  only "Jarvis")
- Toggle in CFG; pauses automatically while the in-app mic is active
- Shows a minimal ongoing notification while listening

**Screen-control agent** (accessibility service)
- `what's on my screen` — reads the visible UI as plain text
- `tap Settings` — clicks a visible element by name; `tap 500 1200` taps coordinates
- `scroll down` / `scroll up` / `swipe left` — gestures
- `go back` / `go home` / `recents` — global navigation

**Extras**
- **Credits popup** on launch — "Made by Shakamarrol in collaboration
  with Antigem", dismissed with OK (pass `-e cfg_silent true` to skip)
- Floating, draggable reactor bubble overlay (tap to reopen the HUD)
- Config screen (CFG cell) for API base URL, key and model

## Install

Download `jarvis-hud.apk` from the
[latest release](../../releases/latest), copy it to your phone and
open it (allow "install from unknown sources" when prompted).

## Build from source

Requires a JDK (11+), `aapt2`, `d8`, `apksigner` and an
`android.jar` (platform 34). No Gradle needed.

```sh
bash build.sh          # -> build/jarvis-hud.apk
```

On Termux/Android the SDK's x86 binaries will not run — install
native tools instead:

```sh
pkg install aapt2 apksigner
```

The signing key (`debug.keystore`) is generated at the project root on
first build and must stay there: `build.sh` wipes `build/` each run, so
a keystore inside it would change on every build and break updates.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | voice input **and** the always-on wake word |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | notification reader — **you** enable it via the CFG button (or `cmd notification allow_listener`) |
| `INTERNET`, `ACCESS_NETWORK_STATE` | cloud AI, weather, status |
| `SYSTEM_ALERT_WINDOW` | floating bubble |
| `SEND_SMS`, `READ_CONTACTS` | "send sms to …" skill (asked on first use) |
| `SET_ALARM` | "set alarm for …" |
| `CAMERA` | "take photo" |
| `FOREGROUND_SERVICE` | keeps the overlay bubble alive |
| `BIND_ACCESSIBILITY_SERVICE` | screen-control agent — **you** enable it in Settings → Accessibility (or via `adb`/Shizuku `settings put secure enabled_accessibility_services`) |
| `VIBRATE` | feedback |

## Configuration

Open **CFG** in the app:

- **Base URL / API key / Model** — any OpenAI-compatible service, or
  tap **USE FREE CLOUD** for the keyless preset
- **Floating reactor bubble** — toggle the overlay

## License

MIT
