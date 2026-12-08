# Andrex

[简体中文](README.md) | **English**

Andrex (Android + Rex) is a fully native Android client that connects to a
[Rex](https://www.superlogical.com/rex/docs/what-is-rex) server over SSH, so you
can do vibe coding and remote-control a computer from your phone.

- Kotlin + Jetpack Compose, with no Flutter or WebView.
- Terminal rendering via `org.connectbot:termlib` (libvterm).
- SSH via `sshj`; the control and terminal-data WebSockets run directly over
  the SSH channel.
- Works through frp/NAT relays: as long as the SSH port is reachable, for
  example `ssh://user@example.com:6022`.
- English and Chinese UI following the system language; phone and tablet
  layouts.

> This is an unofficial third-party client and is not affiliated with
> Superlogical or the Rex project.

## Features

- Host management: name, address, port, username, password, plus custom `rex`
  command and `REX_SERVER`.
- TOFU host-key pinning: the `SHA256:` fingerprint matches OpenSSH
  `ssh-keygen -lf`.
- Passwords are encrypted with an Android Keystore AES/GCM key.
- Session list, window and pane (split) switching, rename, close, and destroy.
- Terminal: 256-color/true color, cursor, font scaling, and clickable links.
- Quick-key bar: Esc/Tab/Ctrl/arrows/PageUp/PageDown and more, with drag-to-
  reorder customization.
- Prompt bar: send text to an agent terminal with one tap.
- Touch scrolling in full-screen TUIs (agent CLIs, `less`, `htop`, etc.):
  sends mouse-wheel events when the app enables mouse reporting, otherwise
  falls back to PageUp/PageDown.
- Screen refresh: a toolbar button, automatic refresh when returning to the
  foreground, and automatic re-sync at the device's size when a session opens —
  fixing garbled screens after switching between PC and phone.
- Local port forwarding (`127.0.0.1`), program status, connection RTT,
  connection logs, and per-stage timings.
- Optional Tailscale hint and shortcut.
- Disconnects 60 seconds after the app goes to the background; Rex sessions
  keep running on the server and reconnect automatically when you return.

## Requirements

- Android 7.0 (API 24) or newer.
- The remote machine must be reachable over SSH and have Rex installed/running
  (`rex` in `PATH`, `~/.local/bin`, Homebrew, or inside `Rex Server.app`; a
  custom command can also be set per host).
- With an frp or similar relay, you only need to expose the SSH port; the
  client treats it as a regular SSH connection.

## Install

Install from the `release/` directory:

```sh
adb install -r release/andrex-1.0.apk
```

You can also copy the APK to your phone and open it to install. Checksums are
in `release/SHA256SUMS`:

```sh
shasum -a 256 -c release/SHA256SUMS
```

> The published APK is signed with the debug key so it can be installed
> directly for evaluation. Configure your own release signing before
> distributing it.

## Usage

1. On the Hosts screen, tap `+`, enter the address, port, username, and
   password, then save.
2. On the first connection the host-key fingerprint is shown; verify it
   against the server and trust it.
3. After connecting, pick a session and a pane to open its terminal.
4. The floating bar at the top of the terminal provides back, window/pane
   hierarchy, and refresh.
5. The bottom area contains the quick-key bar and the prompt input; drag the
   sliders icon on the right to reorder quick keys.
6. When using multiple clients (for example a PC and a phone), returning to the
   phone refreshes automatically; you can also tap the refresh button.

## Build

Requirements:

- JDK 21
- Android SDK Platform 37.1 and Build-Tools 37.0.0
- The bundled Gradle Wrapper

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk`.

Run the unit tests:

```sh
./gradlew :app:testDebugUnitTest
```

## How it works

- `SshTransport` opens a single SSH connection, discovers the remote `rex`
  binary, runs `rex __internal dial-stdio`, and opens two WebSocket channels
  over it: control and terminal data.
- `RawWebSocket` implements RFC 6455 (masking, fragmentation, ping/pong, 20 s
  keepalive, and RTT measurement).
- `RexConnection` implements `rex.control.v1`: hello/welcome, request/response,
  events, `session.bootstrap`, reconnect tokens, and exponential-backoff
  reconnect.
- `RexDataConnection` implements `rex.data.terminal.v1`: ticket, binary HELLO,
  WELCOME nonce, the `GHOSTSNP` snapshot boundary, and subsequent incremental
  VT bytes.
- `TerminalSession` rebuilds the screen with
  `com.superlogical.terminal.format(format: "vt")` and then consumes the
  incremental VT stream; input goes through `terminal.write` and resizes go
  through `terminal.resize`.
- On refresh, the client re-sends its local rows/columns and re-owns the block
  before fetching the snapshot; incremental bytes that arrive during the
  refresh are buffered and replayed in order so they never interleave with the
  snapshot.
- `TerminalModeTracker` parses alternate-screen and mouse modes from the VT
  stream and decides whether a touch swipe sends wheel events or
  PageUp/PageDown.
- `AppViewModel` owns hosts, sessions, views, pane state, ports, logs, RTT, and
  connection stage timings.

## Security

- Passwords are encrypted with an AES/GCM key generated by the Android
  Keystore and stored only on the device.
- Host keys are pinned after the first trust decision; later fingerprint
  changes require re-confirmation.
- There is no analytics, telemetry, or third-party reporting. The app only
  connects to the SSH hosts you configure.

## Project layout

```
app/src/main/java/com/hrex/rexnative/
  net/     SSH, WebSocket, and the Rex control/data protocols
  term/    Terminal sessions and VT mode tracking
  state/   Host storage, credential encryption, AppViewModel
  ui/      Compose screens and components
  model/   Data models
app/src/main/res/values{-zh}/  English/Chinese strings
release/   Prebuilt APK and SHA256
```

## Known limitations

- Password authentication only; private keys, jump hosts, and file transfer
  are not implemented yet.
- No foreground service; the app disconnects 60 seconds after going to the
  background (server-side sessions are unaffected).
- Terminal capabilities depend on termlib/libvterm rendering support.
- The published APK uses the debug signing key.

## License

Released under the [MIT License](LICENSE).

Copyright (c) 2026 hihu

## Acknowledgements

- [Rex](https://www.superlogical.com/rex)
- [ConnectBot termlib](https://github.com/connectbot/termlib) (libvterm)
- [sshj](https://github.com/hierynomus/sshj)
- [Bouncy Castle](https://www.bouncycastle.org/)
