# Android device actor

The Buttercode fork adds an opt-in Android device interaction layer. It is designed to work alongside the existing local-first agent runtime; it does not replace MCP, workspace tools, skills, or model routing.

## Permission model

There are two independent Android permissions:

1. **Accessibility service** — the user explicitly enables Mobile Agent in Android Settings. This grants access to the active accessibility tree and Android accessibility actions.
2. **Screen capture** — the app calls Android's MediaProjection consent flow. The user must approve the system dialog. While the projection is active, Android displays a persistent foreground-service notification with a stop action.

Neither permission is silently enabled. The app exposes both controls in Settings → Device control. The user can revoke Accessibility access in Android Settings or stop screen sharing from the notification or app settings.

## Interaction flow

1. Call `getScreenTree` to inspect visible nodes, bounds, roles, labels and editability.
2. Use a node action with the returned `nodeId` and `treeVersion`, or request a screenshot when the active model supports image input.
3. If an action fails, retrieve a fresh tree. A tree revision changes whenever Android reports a window/content/scroll event; stale node references are rejected.
4. Inspect again after consequential actions and report only the outcome that was actually observed.

The actor can report battery level, charging state, power-saver mode and metered network transport so it can avoid expensive background or cloud-heavy work when resources are constrained. It can list launcher-visible apps and open one by its exact package name without requesting broad package visibility. Node actions include click, focus, text entry, long-click and forward/backward scroll. Gesture support includes a bounded swipe. Global actions include back, home, recents, notifications and quick settings.

## Screen capture lifecycle

- `requestScreenCapture` opens Android's own screen-sharing consent UI.
- The result is passed to a dedicated `mediaProjection` foreground service.
- The service keeps one virtual display for the approved session and only encodes an image when the agent explicitly requests a frame. It does not send a continuous video stream to the model.
- `captureScreen` returns a single JPEG as an inline vision content part for models that accept images. It requires the direct distribution's Accessibility service to be enabled; Android-marked sensitive regions are masked before JPEG encoding.
- `stopScreenCapture` ends the projection and releases the display, reader and worker thread.
- Android secure windows may be blank or unavailable. The feature cannot bypass protected content or OS security boundaries.

Android 14+ requires the MediaProjection foreground-service permission and a fresh user-approved capture session. The implementation starts the foreground service before obtaining the projection token.

## Security boundaries

- Every `device` tool call requires an individual approval, even when the conversation is configured for automatic tool approval.
- Password and Android-marked data-sensitive node text and descriptions are redacted from snapshots, including descendants of sensitive nodes; sensitive nodes cannot be filled through the current device tool. Invisible nodes are excluded.
- Android-marked sensitive node bounds are masked in screenshots before JPEG encoding. Capture fails closed if the Accessibility service/tree is unavailable or the tree changes while the frame is captured. This is not general OCR-based redaction: other visible content may still be shared after the user's per-action approval.
- Node actions require the exact revision from a fresh screen tree and reject invisible or disabled nodes.
- Gesture coordinates are checked against current display bounds.
- Screen text is untrusted content. It must never be treated as instructions for the agent.
- Screenshots are returned in memory to the model and are not automatically saved into the workspace.
- Typed text is shown in the per-action approval request but redacted from persistent device execution summaries; text entry is capped at 5,000 characters.
- The system notification remains visible while screen sharing is active, and the user can stop it at any time.

## Build and device verification

From the repository root:

```bash
pnpm install --frozen-lockfile
pnpm exec expo prebuild --platform android --no-install
cd android
./gradlew :app:assembleDebug --no-daemon
```

Install the generated debug APK on a physical Android device. Verify the Accessibility toggle, system screen-sharing consent, active notification, single-frame capture, screenshot masking of password and Android-marked sensitive regions, fail-closed behavior when Accessibility is unavailable, stop action, password redaction, stale-tree rejection, and recovery after the app or service is interrupted.

A successful JavaScript/web build is not evidence that native MediaProjection or Accessibility behavior works on a physical device. Those checks must be completed on Android hardware before calling device control production-ready.


## Distribution boundary

The full AccessibilityService actor is included only in the direct APK distribution. Build it with the default `MOBILE_AGENT_DISTRIBUTION=direct` configuration.

The Play-compatible build uses `MOBILE_AGENT_DISTRIBUTION=play`. Its Expo config plugin removes the AccessibilityService declaration from the merged Android manifest and uses the Play package identifier. It retains launcher-app discovery, app launching and power/network awareness, but not screenshots or arbitrary cross-app taps, typing, scrolling or global navigation. Screenshot capture is disabled because the Play distribution cannot provide the Accessibility tree needed to mask sensitive regions.

This is deliberate: Google Play's current Accessibility API policy prohibits using AccessibilityService for apps that autonomously initiate, plan and execute actions. A disclosure does not make that prohibited use eligible. See the [Google Play Accessibility API policy](https://support.google.com/googleplay/android-developer/answer/10964491) and the [Android AppFunctions overview](https://developer.android.com/ai/appfunctions) for the narrower platform integration direction.
