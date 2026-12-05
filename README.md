[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

**Control from iPhone, Android, or PC — Run on any spare Android phone.**

A request such as “Open Naver” runs locally and uses zero model calls. The controller shows receipt next to the command field and reports completion when the worker confirms the requested app is in the foreground.

Describe the goal, for example “Draft a post on this screen” or “Open Naver, then Naver Blog, and draft a post.” On beta 12, connecting Pickle makes it the default operator for that spare phone. It can open apps, enter text and publish the requested post from the first step.

| Role | Supported platforms | Entry point |
| --- | --- | --- |
| Controller | iPhone / iPad | Safari or the home-screen PWA |
| Controller | Android | Mobile web, PWA or controller mode in the APK |
| Controller | Desktop | Current desktop browser |
| Controller | ChatGPT app or web | A Custom GPT with Actions configured for this relay |
| Worker | **Spare Android 10+ phone required** | Worker mode in the APK with the user-enabled accessibility service |
| Optional worker vision | Android 11+ | Owner-enabled screen capture in supported windows |

## Quick start · three steps

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

<!-- Cloudflare copies the self-contained relay-server directory when Change03/pocket-worker is public. -->
The button becomes available to other people when this repository is public. With this private repository, its owner can already use the Cloudflare dashboard to import it from GitHub, set the root directory to `relay-server`, and add the `SETUP_CODE` secret. Allow roughly three minutes of hands-on setup. Email delivery, the cloud build and Android updates can take longer. [Cloudflare deploy buttons](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

1. **Start your free relay · about two minutes.** Sign up for Cloudflare Workers Free, which does not require a payment card. Verify your email, click the badge and connect GitHub. In the setup-code field, enter a private 20-character or longer code from your password manager. Open the new `workers.dev` address, enter that code once and choose a different administrator password of at least 12 characters. A registration QR appears. Keep the Cloudflare secret saved in this deployment.
2. **Prepare the spare phone · about one minute.** Install the signed APK on Android 10 or newer. Open **Worker → Scan controller QR** and scan the code on your own relay. The app saves the address and registers the device together. Follow the four setup cards for Accessibility, optional battery exemption, ChatGPT or an API key, and pairing. Start the worker session. [Download the latest APK](https://github.com/Change03/pocket-worker/releases)
3. **Send your first command.** On iPhone, open the relay in Safari and choose **Share → Add to Home Screen**. An Android phone or desktop can use the same web page. To connect two Android phones entirely in the APK, open **Pair a controller** on the worker, then **Controller** on your other phone. Scan in the app or type the six digits. Confirm the matching phrase on the worker. Send “Open Naver” or give it a search. Custom GPT Actions are optional.

The two QR codes have different scan directions. The web registration QR goes **into the spare phone**. The worker’s QR goes **into another controller**. Each expires after five minutes. Without a camera, open **Settings**, enter the same relay address on both phones and choose **Test connection**. The app accepts a hostname with surrounding spaces or a trailing slash. The controller can also enter the six digits shown by the worker. To replace a code, open **Pair a controller → Get a new pairing code** on the spare. The six digits and QR change together, and the timer shows the time left on the relay. Enter the new code on the controller and match the phrase on both phones. Existing connections stay online.

The controller picks up the browser or Android language automatically. Use its language button to switch between English and Korean. New jobs retain the language selected when created. Dates and countdowns use the controller's local time zone.

## Watch the spare phone live

1. On the paired Android worker, tap **Live screen → Share screen**. In Android’s prompt, select the app or display to share. Choose the whole display to follow the agent between apps.
2. On the Android controller or personal web controller on iPhone or PC, select that device and tap **Watch live**. You can keep sending commands while watching.
3. Tap **Stop watching** on the controller or **Stop sharing** on the worker. The Android notification also has a stop button. Each new session asks for consent on the worker. Locking the worker or closing the viewer ends the stream. Android protects secure windows from capture. [Android screen sharing](https://developer.android.com/media/grow/media-projection)

The stream is view-only, video-only WebRTC. The relay matches one personal controller to its paired worker and exchanges the connection details. Video goes directly between devices, outside the Workers request and storage paths. Direct connections work on compatible Wi-Fi and mobile networks. If the video cannot connect, try both devices on the same Wi-Fi. Relay administrators can optionally configure Cloudflare Realtime TURN using the Worker secrets `TURN_KEY_ID` and `TURN_KEY_API_TOKEN`. The relay issues temporary ICE credentials when both participants join. TURN usage follows the Realtime service’s separate pricing. [Cloudflare TURN credentials](https://developers.cloudflare.com/realtime/turn/generate-credentials/) · [Cloudflare TURN pricing](https://developers.cloudflare.com/realtime/turn/faq/)

Only a signed-in personal controller can watch. Delegate tokens and Custom GPT Actions cannot open the video channel.

## How it runs

```mermaid
flowchart LR
  P["iOS / Android / desktop PWA"] <-->|"HTTPS and WSS"| R["Cloudflare Worker"]
  C["Android controller / ChatGPT Actions"] -->|"OAuth and HTTPS"| R
  R --> O["Owner-scoped SQLite Durable Object"]
  R --> A["Pairing and OAuth registry"]
  W["Spare Android phone"] <-->|"Hibernating WSS"| O
  W <-->|"Screen tree / optional vision → one action"| L["ChatGPT plan / OpenAI API / Gemini"]
  W <-->|"AccessibilityService"| N["Foreground and installed apps on the spare phone"]
```

The web app and relay share one origin. Browser credentials stay in Secure, HttpOnly cookies. The service worker caches the public app shell. Commands, profiles and approval data come from authenticated requests. The Android worker connects outbound and can run behind a home router.

When a banner rotates or a timer ticks, the worker looks for the same control in the current screen. If it loses the target twice in a row, your controller asks you to check the phone and reply to resume.

The model returns one action and a short `display_status` per step. The worker independently validates the app, screen and target. A sensitive action requires a single-use decision bound to that job, observation and action digest. Approval expires after 180 seconds or at the job deadline. The worker re-reads the original node and button label immediately before clicking. A changed label, amount or screen cancels the run. Runs stop at 20 steps or 15 minutes. During a job, pull down the worker’s notification shade to see its progress or tap **Stop**. You can also end the session in Pocket Worker. The editor stays fully visible. If an editor puts its caption inside a clickable container, the worker reads that caption and identifies **Publish** before acting. A connected phone operator can perform ordinary publishing. **Save draft** remains available as a separate action. With vision enabled, Android 14+ captures the selected app window. On Android 11–13 the worker crops the display capture and skips frames when another window overlaps the app. The worker pauses at protected fields and asks the owner to handle verification directly on the device.

## Model access and device operation

- **ChatGPT plan.** The worker uses the official local OSS Sign in with ChatGPT flow with a system browser, dynamic registration, PKCE, an on-device loopback callback and validated ID token. Eligible accounts can authorize plan usage without a separate API key. The worker requests its authorized model list and sends a non-stored, streamed Responses request. OpenAI offers plan usage to eligible Plus and Pro accounts in participating apps, including open-source partners and selected private clients. Eligibility for this private distribution has not been confirmed. [Integration eligibility](https://developers.openai.com/siwc/quickstart) [Official sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) · [Model inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)
- **API key.** OpenAI and Gemini accept a key and a model available to its owner. Android Keystore protects keys and refresh tokens. Model input goes directly from the worker to the provider. Provider billing and quotas apply. For independent controller identity, register the relay's HTTPS callback and configure its Identity credentials. [Identity options](https://developers.openai.com/siwc/quickstart)
- **Spare phone.** Enable Accessibility from the checklist. For prolonged use, review battery optimization and the developer option to keep the display on while charging. Secure keyguard requires local unlock. The foreground worker takes a bounded partial wake lock during a job. The dim, shifting standby screen shows charge and battery temperature. The owner can use the manufacturer's 80% charge protection if available. Third-party Android battery policies affect background availability. [Android accessibility](https://developer.android.com/guide/topics/ui/accessibility/service)

## Connect a Custom GPT in about five minutes

1. Pair the worker, then open the GPT editor on the web. Select **Actions → Import from URL** and enter the schema link above.
2. Select **OAuth**, set `GPT_CLIENT_ID` and `GPT_CLIENT_SECRET` under your Cloudflare Worker’s **Settings → Variables and Secrets**, enter the same values in the editor, enter the relay origin plus `/oauth/authorize` and `/oauth/token`, and set the scopes to `devices.read commands.read commands.write approvals.write`.
3. Copy the exact callback URL shown in the editor and register it using the relay operator key. Open your own relay address followed by `/setup/gpt`.
4. Instruct the GPT to select the requested paired worker, pass the user's preferred `language`, keep the returned command ID, and show the proposed effect and original button before requesting an explicit approval or denial.
5. Ask it to list your workers, submit a harmless search, then check the result. Actions return HTTP 202 for long-running work. The PWA shows live updates while open. [Actions authentication](https://developers.openai.com/api/docs/actions/authentication) · [Production limits](https://developers.openai.com/api/docs/actions/production)

## Using with External Cloud Agents (Pickle, Muse, Operator/dot)

Install beta 12 or later over the existing APK and start the worker session. In the personal web controller, select your paired phone and open **Control your spare phone with Pickle**.

1. Tap **Copy Pickle connection link**. The default **Spare phone** connection gives Pickle ordinary app controls immediately. If you already shared a beta 11 phone link, copying it here once adopts that same URL.
2. Send the private link to Pickle, Muse or Operator/dot once. Opening it connects the agent to the paired worker automatically. Tell the agent what to do. It can reopen the same link for later tasks. After reloading or signing back in, **Manage connections → Copy link** retrieves the same link.
3. Tell Pickle “Open my blog and post ‘Pocket Worker success’.” It uses the current app or opens another, fills the editor and publishes. You can also send a goal from the personal controller. **Pickle · direct control** is selected for a connected phone. Pickle sees that same `TASK_GOAL` when it opens or refreshes its link. Its browser must be active to choose actions. Select **AI on the spare phone** to run a local-model job. Payments, destructive actions, device permissions and account verification still need the owner.
4. The link has no expiration date. **Manage connections → Disconnect link** revokes it immediately and requests cancellation of its active job. Unpairing the worker also disconnects its links. Existing timed kits keep their expiry and reviewer. To switch, share the new link once. **Connection options** still offers one-hour and 24-hour kits and command-only access. Choose **One app** to share a specific app with its own reviewer. Existing one-app links retain their original scope.

| Action | Personal controller | Delegate |
| --- | --- | --- |
| Status and timeline | Paired devices and jobs | Granted devices and this token’s jobs |
| Create or cancel a job | Own devices | One active job per token, cancel own jobs |
| Read current app controls and send a single action | Share one spare phone or one app | Direct token, own active job only |
| Approve a pending action or answer a worker question | Yes | A phone operator acts directly on ordinary controls and can answer a marked routine question. Protected requests go to the owner. A one-app reviewer can handle its own job. |
| Pair or remove devices | Yes | HTTP 403 |
| List, create or revoke delegate tokens | Authenticated admin web session | HTTP 403 |

Delegate API routes are `GET /status`, `POST /jobs` (deviceId, requestId, goal, optional en/ko language), `GET /jobs/{id}`, and `POST /jobs/{id}/cancel`. Use the same requestId when retrying a submission. Direct grants can also submit `POST /jobs/{id}/actions` with the current turn ID. A turn contains up to 32 labeled controls and eight short text excerpts. Field values and screenshots are omitted. The relay clears the view after an action, cancellation or expiration (up to 180 seconds). An owner can issue a single-app direct key with `reviewer` set to `delegate`. This key can call `POST /jobs/{id}/approve` with the current `approvalId`, `observationId` and `actionDigest`, or `POST /jobs/{id}/answer` with `questionId` and `answer`. The relay records the decision maker. One-app keys created without this option use owner review. The admin web API also accepts `POST /delegates/link` with `deviceIds` (one paired device) with `controlScope:"phone"` and `operator:true`, or `directApp` and `reviewer` for one app. Phone jobs offer `OPEN_APP` and `HOME`. The app chooser shows up to 24 eligible names and accepts another exact installed name. Android settings, credential utilities and protected screens require the owner. One reusable link is kept per owner, device, app and reviewer, with a separate phone link. Supplying `linkId` copies only that existing link. The owner can list connections with `GET /delegates` and disconnect one with `DELETE /delegates/{id}`. Writes require a same-origin admin session. The owner’s SQLite object enforces a sliding 12 requests per minute, 600 accepted requests, 10 new jobs and 40 acknowledged GPT call attempts per token per UTC day. Excess requests return 429. Cloudflare counts incoming Worker requests even when the application rejects them. There is no automatic network polling on the delegate page.

## Relay usage and retention

`GET /status` reports owner-scoped counters, estimates against the free request and SQLite-write allowances, ChatGPT/OpenAI call attempts, recent jobs and the next UTC midnight. Android device tokens see their own device. A connected socket with at least 60 seconds without business activity is shown as **Hibernating · idle estimate**. The browser prioritizes WebSocket updates. Visible running or approval jobs can request a fallback update after 2.5 quiet seconds. Idle dashboards refresh every five minutes or on demand. Hidden pages suspend reads and close the socket. Returning to the foreground fetches one snapshot.

The relay uses `acceptWebSocket`, hibernation event handlers and `setWebSocketAutoResponse`. Application ping/pong needs no SQLite write. Midnight rollover uses UTC day keys without a timer that wakes every idle owner. Due alarms expire jobs and delete terminal records after 24 hours. The database stores bounded summaries and at most 48 recent transitions per job. Raw screenshots and full UI trees stay out of the relay. Account-level metering is available in Cloudflare. [Protocol and self-hosting](relay-server/protocol.md) · [Cloudflare free quotas](https://developers.cloudflare.com/durable-objects/platform/pricing/)

## Build and verify

| Directory | Contents |
| --- | --- |
| [android-agent](android-agent/) | Kotlin, Compose Material 3, AccessibilityService, providers, approval engine, WebSocket clients, EN/KO resources |
| [relay-server](relay-server/) | Durable Objects, pairing, OAuth, [OpenAPI](relay-server/openapi.yaml), local integration tests |
| [relay-server/web](relay-server/web/) | Mobile-first PWA, icons, manifest, constrained offline cache, EN/KO dictionaries |
| [Design](docs/controller-design.ko.md) · [Implementation prompt](docs/implementation-prompt.ko.md) | Controller screens, status contract and development requirements in Korean |

Use JDK 17 or 21, Android SDK 36.1 and Build Tools 36.0.0. On Windows use `gradlew.bat`.

```sh
cd android-agent
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Run `:app:connectedDebugAndroidTest` on a dedicated emulator for the approval and step-limit tests. To exercise real native touch, text and scroll, build the debug and test APKs with `-PpocketWorkerInstrumentFixture=true`, install them on a disposable emulator, enable Pocket Worker Accessibility, and run the instrumentation suite. The release target excludes the fixture package. Override the prefilled relay with `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`.

```sh
cd relay-server
npm ci
npm test
npm run dev
```

Node 22.12+ is required. Tests start a local Wrangler runtime with temporary SQLite storage and generated test credentials. Production wiring excludes the test harness. The dashboard deploy button configures a fresh SQLite relay. Operators can also deploy with Wrangler. [Relay operations](relay-server/protocol.md)

### Beta verification

The local Wrangler suite covers native and web login, pairing, tenant isolation, hibernation auto-response, accounting, UTC rollover, expiration and cleanup. Android tests cover reconnect policy, rejected, duplicate and expired approvals, target changes and the step limit. The optional `pocketWorkerSecondFixture` instrumentation argument takes the package of an installed second test app. The manifest under `android-agent/test-fixtures/atlas` defines the offline Atlas Lab fixture used to verify native app switching and Home. A dedicated emulator exercises text entry, clicks and scrolling beside a changing banner. It also checks that covered, replaced or ambiguous targets receive no click. Mobile WebKit and Chromium tests cover pairing via a QR link and approving an actual relay job. Physical iPhone installation, end-user model inference, third-party app accounts and 24-hour endurance require device-specific testing.

## License, funding and disclaimer

Pocket Worker is licensed under the **GNU Affero General Public License v3.0 only**. The Gradle Wrapper retains its upstream Apache-2.0 license. Funding entries can be enabled by adding the maintainer's actual GitHub Sponsors, Buy Me a Coffee or custom links to the template. [License](LICENSE) · [Third-party notice](NOTICE) · [Funding template](.github/FUNDING.yml)

This project is for personal research and automation on devices and accounts you control. Follow the terms of the apps and model providers you use, review actions before authorizing them, and take responsibility for their results. This distribution is a sideloaded Android APK. Google Play restricts autonomous accessibility use in general-purpose apps. The project uses official sign-in through the system browser. [OpenAI terms](https://openai.com/policies/terms-of-use/) · [Google Play accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491)

## Troubleshooting

- **Cloudflare reports 10034.** Open the verification email for the account you deployed to. Resend it from your profile if needed, then retry the deployment. If that same verified account continues to return 10034, contact Cloudflare account support. [Verify an email address](https://developers.cloudflare.com/fundamentals/setup/account/verify-email-address/)
- **The workers.dev address does not open.** In Workers & Pages, set **Your subdomain**. Open your Worker, enable its workers.dev route under **Settings → Domains & Routes** and copy the full address into the app’s connection test. [Configure workers.dev](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/)
- **The accessibility switch is grey on Android 13+.** On the worker, open **Accessibility → Switch unavailable? → Open Pocket Worker app info**. For a trusted APK, choose **⋮ → Allow restricted settings**, then return to Accessibility and enable the service. Availability depends on the phone and its management policy. [Android restricted settings](https://support.google.com/android/answer/12623953)
- **The phone stays plugged in.** If your phone offers a charge limit, choose 80% in its battery protection settings. The idle dashboard shows battery temperature and charge level. [Pixel charging options](https://support.google.com/pixelphone/answer/6090612)

On the `127.0.0.1` page, tap **Return to Pocket Worker**. You can also switch back from recent apps. The worker exchanges the one-time code when the app is in the foreground. **ChatGPT plan connected** appears after the app verifies your account and granted permissions. Before signing in, **Test OpenAI sign-in connection** checks the phone’s access to OpenAI and its public signing keys. For `HTTP 400 / invalid_grant`, start a fresh sign-in in the app. For `DNS`, `TLS` or `TIMEOUT`, follow the guidance above the diagnostic. If you need help, share only that diagnostic line. [OpenAI sign-in flow](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
