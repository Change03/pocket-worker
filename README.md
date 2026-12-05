[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

Control from iPhone, Android, or PC — run native apps on a spare Android phone. The APK goes on the spare phone. Use a browser on your everyday device, or tell Pickle what to do in its chat.

| Where | What you need |
| --- | --- |
| Spare phone that runs the apps | Android 10 or later, Wi-Fi and Pocket Worker |
| Personal phone or computer | iOS Safari or its home-screen PWA, an Android browser, or a desktop browser |
| Optional agent | Pickle, Muse or Operator/dot with a private direct-control link, or a ChatGPT Custom GPT with Actions |

**Already connected?** Install the update over the existing APK on the spare phone. Start its session if needed, then reopen your existing Pickle link or web controller. [Download the beta 17 APK](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.17/pocket-worker-v0.1.0-beta.17.apk) · [Release notes and checksum](https://github.com/Change03/pocket-worker/releases/tag/v0.1.0-beta.17)

## First-time setup in three steps

### 1. Open your relay in a browser

The relay is the website that connects your devices. If you already have its address, open it. If the spare phone is already registered and showing a code, skip to step 3.

To create your own relay, verify your Cloudflare account email, click the deployment button, and connect GitHub. A free Workers account is sufficient. In the deployment form, save a private setup code of at least 20 characters as `SETUP_CODE`. Open the generated `workers.dev` address, enter that code once, and choose an administrator password of at least 12 characters. The registration QR appears in the administrator dashboard. Allow extra time for email and deployment.

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

The public deployment button requires a public source repository. While this repository is private, an authorized account can import it from GitHub in Cloudflare and set the root directory to `relay-server`. GitHub also requires repository access to download private release assets. [Cloudflare deploy buttons](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

### 2. Prepare the spare Android

1. Install the release APK. On the spare phone tap **Scan controller QR** and scan the registration QR shown on the administrator’s website. This fills the relay address and registers the phone. If you already registered it, keep that connection.
2. In Pocket Worker tap **Accessibility permission**, open Android settings, turn on **Pocket Worker device control**, and return to the app.
3. Tap **Start worker session → Allow and start session**. Leave the phone connected to Wi-Fi. You are ready when Pocket Worker shows **Online**. Pickle and browser direct control can start with just device registration and Accessibility. Configure a model only if the spare phone will interpret natural-language jobs itself.

### 3. Connect the browser or Pickle

| What you want to do | How to connect |
| --- | --- |
| Control the phone from a browser | On the spare phone open **Connect to the web controller** and show a pairing code. In the other browser open your relay, choose **Sign in with device code**, enter the six digits, and confirm the matching phrase on the spare phone. One online phone opens directly. |
| Tell Pickle what to do | In the administrator dashboard, select the spare phone and choose **Copy Pickle connection link**. Send the private link to Pickle once. Give your instructions in Pickle’s chat. |
| Add an icon on iPhone | Open the relay in Safari and choose **Share → Add to Home Screen**. |

The QR shown **in the browser** registers a spare phone. The QR or six digits shown **on the spare phone** sign another browser into its controls. Pairing codes last five minutes. To replace one, tap **Get a new pairing code**. To switch phones in an existing browser session, open your relay with `/?pair=1`. Administrators can find device management at `/?manage=1`.

## Using with External Cloud Agents (Pickle, Muse, Operator/dot)

Try “Open my blog, title the post ‘First test’, write ‘The body is here’, and save a draft.” The agent opens its link, sees the current phone controls, and acts on each new screen. Publishing an ordinary post needs no separate Pocket Worker approval. The session stops before a protected transaction or account authorization. A reusable phone link can be revoked immediately in **Manage connections**. [Direct-control protocol and token limits](relay-server/protocol.md)

**Writing a post.** Enter the title and body separately. On Android 13 or later, use **Post body** even when the writing screen lists only the title. The worker looks for the body field or its placeholder and can use the title keyboard’s **Next** action. It checks the active editor before inserting. If the keyboard is unavailable, it can fill a focused, empty Android text field and read the result back. This preserves existing draft text. If it stops before insertion, the controller explains what it found and keeps the unsent text in the same open tab for retry. If insertion was sent but could not be verified, check the draft before retrying.

## Keep the spare phone available

| What you see | What to do |
| --- | --- |
| The display times out while another app is open | Keep **Display and battery → Keep screen ready during work** enabled. This is on by default. The worker wakes an unsecured phone when a new or active job needs its screen. |
| The phone sleeps between jobs on a charger | Open **Display and battery → Open charging display settings**. Enable **Stay awake** in Developer options. To reveal Developer options, tap **Build number** seven times under About phone (on Galaxy, under Software information). |
| You press the power button during a job | The screen turns off, then wakes for the next interaction. The same job continues. Use **Stop** in the spare phone notification to end it. |
| Android asks for a PIN, pattern or biometric | Unlock the spare phone locally. An active job resumes from the current screen within its deadline. |
| A 24-hour worker spends most of its time charging | Use an 80% charge limit if the phone offers it. The dim standby dashboard shows charge and temperature. Review battery optimization if the session goes offline. |

Power controls vary across manufacturers. The worker releases its job wake locks when work ends. Android still enforces the device lock. [Android power management](https://developer.android.com/reference/android/os/PowerManager) · [Charging display setting](https://developer.android.com/studio/debug/dev-options)

## Live view and model options

- **Watch live.** On the spare phone choose **Live screen → Share screen** and confirm Android’s capture prompt. In the personal administrator dashboard select the phone and choose **Watch live**. WebRTC carries the video. Stop sharing from the spare phone or stop watching in the browser. Locking the phone ends the stream. Secure windows and capture permissions are controlled by Android. The external-agent page receives labeled controls.
- **Worker model.** Under model settings, eligible users can sign in with ChatGPT in the system browser, or enter their own OpenAI or Gemini API key and model. Credentials are protected with Android Keystore. The worker sends model requests directly to the chosen provider. Plan access depends on account and client eligibility. [OpenAI integration guide](https://developers.openai.com/siwc/quickstart)
- **Custom GPT Actions.** Import `https://YOUR-RELAY/openapi.yaml` in the GPT editor. Select OAuth, set the same `GPT_CLIENT_ID` and `GPT_CLIENT_SECRET` on the relay and in the editor, use your relay’s `/oauth/authorize` and `/oauth/token`, and enter `devices.read commands.read commands.write approvals.write`. Register the exact callback shown by the editor at `/setup/gpt`. Ask the GPT to list your devices, then try “Open Naver.” [Action schema](relay-server/openapi.yaml) · [Actions authentication](https://developers.openai.com/api/docs/actions/authentication)

## Troubleshooting

| Symptom | First check |
| --- | --- |
| Cloudflare error 10034 or missing relay address | Verify the deploying account’s email and retry. In Workers & Pages configure **Your subdomain** and enable the Worker’s route under **Settings → Domains & Routes**. [workers.dev setup](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/) |
| Accessibility is greyed out on Android 13+ | In the worker’s Accessibility setup open **Switch unavailable? → Open Pocket Worker app info**. For an APK you trust, choose **⋮ → Allow restricted settings**, then return to Accessibility. Managed-device policies can restrict this option. [Android restricted settings](https://support.google.com/android/answer/12623953) |
| A pairing code is expired or the phone is offline | Get a new code on the spare phone. Check both devices use the same relay address, run **Test connection**, then check the worker session and Wi-Fi. |
| ChatGPT login returns to 127.0.0.1 | Tap **Return to Pocket Worker** on the spare phone and check for **ChatGPT plan connected**. For a token-exchange error use **Check connection** and try a fresh login on that phone. |

<details>
<summary><strong>Architecture, quotas and developer setup</strong></summary>

```mermaid
flowchart LR
  Browser["Personal browser / PWA"] --> Relay["Cloudflare Worker"]
  Pickle["External agent / delegate page"] --> Relay
  GPT["Custom GPT Actions"] --> Relay
  Relay --> DO["Owner-scoped SQLite Durable Object"]
  DO <-->|Hibernating WebSocket| Phone["Spare Android · AccessibilityService"]
  Phone --> Apps["Native apps and editors"]
  Phone -->|Optional model calls| LLM["ChatGPT plan / OpenAI / Gemini"]
```

Jobs run for up to 20 steps or 15 minutes. Model-job approvals bind to the observed action and expire after 180 seconds. The relay reports estimated usage and GPT calls through `/status`, rolls over its counters at UTC midnight and removes terminal jobs after 24 hours. It keeps bounded summaries and uses WebSocket auto-response for keepalives. Raw screenshots and full UI trees stay out of SQLite. [Protocol](relay-server/protocol.md) · [Cloudflare quotas](https://developers.cloudflare.com/durable-objects/platform/pricing/)

| Component | Build or test from its directory |
| --- | --- |
| [Android worker](android-agent/) | JDK 17 or 21, Android SDK 36.1, Build Tools 36.0.0. Run `./gradlew :app:assembleDebug :app:testDebugUnitTest` (Windows uses `gradlew.bat`). |
| [Relay and PWA](relay-server/) | Node 22.12+. Run `npm ci`, then `npm test`. Use `npm run dev` for local Wrangler. |
| Android device tests | Use a disposable emulator with Accessibility enabled. Build with `-PpocketWorkerInstrumentFixture=true`, then run instrumentation with the `pocketWorkerDisposable=true` argument. |

A release build can prefill a self-hosted relay using `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`. Physical phones, third-party editors and overnight battery management can behave differently from the fixtures.

</details>

## License and use

AGPL-3.0-only. Use the project for personal research and automation on devices and accounts you control. Follow your apps’ and providers’ terms, including any terms that apply to browser-session access. You are responsible for the actions you authorize. [License](LICENSE) · [Third-party notices](NOTICE) · [Funding](.github/FUNDING.yml)
