# Mobile Agent

Mobile Agent is an open-source, local-first AI agent for Android. Use supported on-device models for offline work or connect cloud providers when you choose.

## Demo

[![Upstream Mobile Agent demo](https://img.youtube.com/vi/_P_SQ0MW-aU/maxresdefault.jpg)](https://youtu.be/_P_SQ0MW-aU?si=klxA4b7RU3Y2j5iy)

This video demonstrates the upstream foundation; Buttercode-specific device-control work is under active development.

## Features

- Connects with OpenCode, Antigravity, Claude, Codex, Gemini CLI, Qwen Code, Kimi Code, GitHub Copilot, Goose, Cursor, Kiro, and Mistral Vibe.
- Generate/Edit videos without any video generate model.
- On-device models that can run completely offline
- Local-first runtime; cloud providers are optional
- No external server required
- MCP support
- Skills system
- Persistent memory
- Multi-modal support
- Direct access to phone's internal storage
- Android permission-based access
- Community plugins
- Agent-built apps that install to your home screen (no store, no APK)
- Voice to text support.

## Build from source

The Buttercode fork is under active development and does not yet publish a verified APK release. Build a native Android development APK from source:

**Requirements:** Node.js 22, pnpm 10.29.2, Java 17, Android platform SDK 36 and Android build-tools 36.0.0 configured for Gradle.

```bash
pnpm install --frozen-lockfile
MOBILE_AGENT_DISTRIBUTION=direct pnpm exec expo prebuild --platform android --no-install --clean
cd android
./gradlew :app:assembleDebug --no-daemon
```

Install `android/app/build/outputs/apk/debug/app-debug.apk` on an Android device. The default `direct` distribution uses the separate package id `com.buttercode.mobileagent.direct` and includes full AccessibilityService-based device automation. This project uses custom native Expo modules and cannot run in Expo Go.

For a Play-compatible build, set `MOBILE_AGENT_DISTRIBUTION=play` before prebuild. It uses `com.buttercode.mobileagent` and removes the AccessibilityService declaration because Google Play prohibits using AccessibilityService for autonomous agents. The Play-compatible build retains app launching, user-approved screen capture and supported integrations; it does not provide arbitrary cross-app tapping or typing. A Play release still requires a signed Android App Bundle and Play Console review.

For device-control permissions and the MediaProjection capture lifecycle, see [Android device actor](docs/device-control.md).

## Connect a host harness

OpenCode runs directly. Antigravity, Claude, Codex, Gemini CLI, Qwen Code,
Kimi Code, GitHub Copilot, Goose, Cursor, Kiro, and Mistral Vibe run as
host-side ACP harnesses. On the computer that has one or more of those CLIs
installed, start the bridge:

```bash
npx mabridge
```

`npx` fetches the bridge; no install step is required. With no flags it starts
every installed harness on your LAN and prints a five-minute pairing QR. If
OpenCode is installed, the bridge runs its own `opencode pair` flow and folds
that one-time code into the same QR, so OpenCode needs no separate scan. In the
app, open **Settings → Harnesses** and scan the QR. One scan configures every
harness; the stable bridge token is created once and reused across restarts. A
short **Pairing link** is printed under the QR for devices without a camera. The
bridges keep running in the foreground until you press Ctrl+C.

Use `npx mabridge --no-pair` to print the URLs and token instead, or
`npx mabridge --remote` to expose the bridges through a Cloudflare HTTPS tunnel
when your phone is not on the same network. A tunnel URL is public, but every
request still requires the bridge token. See the
[ACP bridge guide](tools/acp-bridge/README.md) for every harness, flags, manual
setup, and security details. The
[Antigravity](tools/antigravity-bridge/README.md) and
[Claude](tools/claude-bridge/README.md) notes remain available for deeper
walkthroughs.

## Contributing

Contributions are welcome. Feel free to open an issue for bug reports, feature requests, or submit a pull request if you'd like to contribute.

## License

This project is licensed under the MIT License.

---

## Buttercode fork

This repository is the Buttercode development fork of Mobile Agent. See [UPSTREAM.md](UPSTREAM.md) for attribution and a clear distinction between upstream functionality and Buttercode-specific work. The fork retains the upstream local-first foundation and adds an independently branded product website and Android device-actor work.

- Product site: https://mobile-agent-site.vercel.app
- Device actor design and permission model: [docs/device-control.md](docs/device-control.md)
- Development branch: `buttercode/full-product`

The Android device actor uses user-enabled Accessibility access for semantic UI inspection and actions, plus a separate Android MediaProjection consent flow for one-shot visual screenshots. Device tool calls require per-action approval. See the device-control documentation for platform limitations and physical-device verification requirements.

This fork is under active development. Native build and real-device checks are required before the device-control additions can be described as production-ready.


## Continuous integration

The fork CI checks distribution configuration, TypeScript, unit tests and model catalogs. The Android distribution workflow builds both variants from a clean Expo prebuild, verifies the merged manifest boundary, compiles the debug APKs and uploads separate 14-day artifacts. The CI runner installs explicit current Android SDK packages rather than the removed legacy `tools` package:

- `mobile-agent-direct-debug-apk` — full UI automation for direct installation.
- `mobile-agent-play-debug-apk` — Play-compatible build without the AccessibilityService declaration.

On a newly created GitHub fork, repository Actions may need to be enabled once in the **Actions** tab before workflows can run.
