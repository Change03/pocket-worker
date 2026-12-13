[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

Control apps on a spare Android phone from a browser on your iPhone, Android phone, or PC. You can tap the controls yourself or give a browser agent, such as Meta Muse or your dot in ChatGPT, a private link to operate the phone. Install the APK on the spare Android.

| Where | What you need |
| --- | --- |
| Spare phone that runs the apps | Android 10 or later, Wi-Fi and Pocket Worker |
| Personal phone or computer | iOS Safari or its home-screen PWA, an Android browser, or a desktop browser |
| Optional AI | A browser agent that can open a link and click or type, such as Meta Muse, a dot in ChatGPT, or Pickle. Custom GPT Actions are also available. |

## Download Pocket Worker for your spare Android

The current Android release is **0.1.0-beta.36**.

| Which APK should I install? | Download |
| --- | --- |
| Follow the phone language. Korean phones open in Korean and English phones open in English. | [Standard APK](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.36/pocket-worker-v0.1.0-beta.36.apk) |
| Open in English on the first launch, even on a Korean phone. | [English APK](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.36/pocket-worker-v0.1.0-beta.36-en.apk) |

Choose one file. Both contain the same controls and both languages. If Pocket Worker is already paired, tap **Update**, open it once and use your existing agent link. When updating an English installation, the English APK remembers a later choice of Korean or System.

The APKs are available to everyone on GitHub Releases. Open the release in your spare phone’s browser, expand **Assets** and tap the `.apk` you chose. The `-en.apk` file is the English edition. The release also includes `SHA256SUMS.txt` with a separate checksum for each APK. [Release files and checksums](https://github.com/Change03/pocket-worker/releases/tag/v0.1.0-beta.36)

[APK download or installation blocked](#install-help) · [Accessibility access denied](#access-help) · [Change the app language](#app-language) · [Connect a browser agent](#browser-agents) · [Send a long post](#long-post)

## First-time setup in three steps

### 1. Open your relay in a browser

The relay is the website that connects your devices. If you already have its address, open it. If the spare phone is already registered and showing a code, skip to step 3.

To create your own relay, verify your Cloudflare account email, click the deployment button, and connect GitHub. A free Workers account is sufficient. In the deployment form, save a private setup code of at least 20 characters as `SETUP_CODE`. Open the generated `workers.dev` address, enter that code once, and choose an administrator password of at least 12 characters. The registration QR appears in the administrator dashboard. Allow extra time for email and deployment.

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

If you use Cloudflare’s manual GitHub import, select `Change03/pocket-worker` and set the root directory to `relay-server`. [Cloudflare deploy buttons](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

### 2. Prepare the spare Android

1. On the spare phone, open the release in your browser. Expand **Assets**, download one APK, then tap the downloaded file and choose **Install** or **Update**. When installation finishes, tap **Open**. If a warning appears, match its wording in the [installation guide](#install-help).
2. In Pocket Worker choose **Accessibility permission → Open accessibility settings**. Select **Pocket Worker device control**, turn it on and confirm. If the switch is gray, follow the [Access denied guide](#access-help).
3. Back in the app, tap **Scan controller QR** and scan the registration QR on the administrator’s website. An already registered phone keeps its connection. When the phone shows **Online**, you can control it from your browser or share an agent link. **Resume remote control** appears after a manual pause.

### 3. Connect your browser or a browser agent

| What you want to do | How to connect |
| --- | --- |
| Control the phone from a browser | On the spare phone open **Connect to the web controller** and show a pairing code. In the other browser open your relay, choose **Sign in with device code**, enter the six digits, and confirm the matching phrase on the spare phone. One online phone opens directly. |
| Ask an AI agent to use the phone | In the administrator dashboard, select the phone and choose **Copy agent link**. Paste the link in a private conversation with your agent and ask it to open the link in its browser. [Muse and ChatGPT dots walkthrough](#browser-agents) |
| Add an icon on iPhone | Open the relay in Safari and choose **Share → Add to Home Screen**. |

The QR shown **in the browser** registers a spare phone. The QR or six digits shown **on the spare phone** sign another browser into its controls. Pairing codes last five minutes. To replace one, tap **Get a new pairing code**. To switch phones in an existing browser session, open your relay with `/?pair=1`. Administrators can find device management at `/?manage=1`.

<a id="install-help"></a>

## If the APK will not download or install

Read the name at the top of the message. A GitHub download, an Android installer permission and a Google Play Protect verdict each have a different next step.

| What you see on the spare phone | What to do |
| --- | --- |
| GitHub shows **404** or a list of files | Open **Releases** on the project’s GitHub page and select the release you want. Under **Assets**, choose the standard or English APK. If the download already finished, open **Files / My Files → Downloads** and tap the APK. |
| Chrome reports a **dangerous** or **suspicious** download before the installer opens | Open **⋮ → Downloads** and read Chrome’s reason. Use the HTTPS link in this repository’s release. If Chrome offers a file check, wait for its result. If the official file is marked dangerous, share its filename and warning with the maintainer for review. [Chrome download warnings](https://support.google.com/chrome/answer/6261569?hl=en) |
| Android says the browser or file manager cannot install unknown apps | Tap **Settings** in that prompt. Allow installation for the app that **opened the APK** (for example, Chrome or My Files), go back, then tap **Install** or **Update**. You can find that switch later by searching Settings for **Install unknown apps**, and turn it off again after installation. [Android installation help](https://support.google.com/pixelphone/answer/7391672?hl=en) |
| **Google Play Protect** offers to scan the app | Choose the scan and wait for the verdict. If installation is offered after the scan, continue there. You can check Play Protect under your profile picture in Google Play. [Google Play Protect help](https://support.google.com/googleplay/answer/2812853?hl=en) |
| **Google Play Protect** says the app is harmful or **App blocked to protect your device** | Keep Play Protect on. In some markets, requesting Accessibility can trigger this block for an app installed from the internet. Note the exact warning, APK filename, phone model and Android version and send them to the maintainer. The maintainer can review that build and appeal an incorrect classification. Use a reviewed release or your administrator’s approved distribution when it is available. [Google’s warning and review guidance](https://developers.google.com/android/play-protect/warning-dev-guidance) |
| A **Samsung Auto Blocker** message explicitly names Auto Blocker | On a personal Galaxy, open **Settings → Security and privacy → Auto Blocker**. Samsung documents temporarily turning it off if you choose to install this trusted GitHub release. Reopen the downloaded APK, finish installation, then turn Auto Blocker back on. For a managed phone, contact the administrator. [Samsung Auto Blocker help](https://www.samsung.com/us/support/answer/ANS10003636/) |
| The update reports a conflicting package or signature | Get the update from the same signing source as the installed copy. If the existing app was a local debug build, keep it installed while deciding how to preserve its pairing. The two APKs in this release share one signing certificate. |

<a id="access-help"></a>

## If the Accessibility switch is gray or says “Access denied”

This part starts **after Pocket Worker is installed**. Accessibility lets the paired operator read the active app and tap or type on the spare phone. Grant it on the spare phone you intend to control.

1. In Pocket Worker tap **Accessibility permission → Open accessibility settings**. Open **Installed apps** on a Galaxy, or **Downloaded apps** on devices using that label. Select **Pocket Worker device control**. If the switch works, turn it on, accept Android’s service prompt and skip to step 4.
2. On Android 13 or later, dismiss the access-denied dialog if it appears. Back in Pocket Worker, open **Accessibility permission → Switch unavailable? (Android 13+) → Open Pocket Worker app info**. You can also long-press the Pocket Worker icon and tap the **ⓘ** button.
3. On **Pocket Worker’s App info** screen, open **⋮ → Allow restricted settings**. Complete Android’s identity check if prompted. Return to the Accessibility list, select **Pocket Worker device control**, and **turn on the service**. Allowing the restricted setting makes this switch available.
4. Back in Pocket Worker, the setup checklist should read **Accessibility service on**. A registered phone with a working relay connection then shows **Online**. To withdraw access later, turn off the same service in Android settings.

If **Allow restricted settings** is missing, check that you opened **Pocket Worker’s own App info** in the profile where you installed it, then revisit the service switch. Menu labels vary by manufacturer. If a work or supervised profile says an administrator blocked the setting, use your organization’s approved process or your own spare phone. [Android restricted settings help](https://support.google.com/android/answer/12623953?hl=en)

<a id="app-language"></a>

## Change the app language

Tap **English** at the top of the Korean home screen, or **한국어** on the English home screen. **Settings → Language** offers **System / English / 한국어**. **System** follows the phone language, with English as the fallback. Android 13 and later also lists Pocket Worker in its app-language settings. Android permission dialogs follow the phone’s settings, and the web controller has its own language button. [Android app languages](https://developer.android.com/guide/topics/resources/app-languages)

<a id="using-with-external-cloud-agents-pickle-muse-operatordot"></a>
<a id="browser-agents"></a>

## Use Meta Muse or ChatGPT dots with the phone

A browser agent opens Pocket Worker’s web controller, reads the phone screen, and uses buttons there to tap or type on the paired Android. Once the phone shows **Online**, select it in the relay’s administrator dashboard and choose **Copy agent link**. Anyone holding this link can operate the phone, so share it in a private conversation.

| If you use… | Where to paste your link |
| --- | --- |
| **Meta Muse** | Open a conversation with Muse. Paste the link and ask Muse to open it in its browser. [Meta’s Muse guide](https://ai.meta.com/muse/) |
| **ChatGPT dots** | Open **Dots** in ChatGPT, choose your dot, and paste the link into that conversation. Ask your dot to use its browser. [OpenAI’s dots guide](https://help.openai.com/en/articles/20001530-getting-started-with-your-dot) |
| **Pickle** | Paste the same kind of link into a private Pickle chat. |

Try this as your first message alongside the link.

> Open this link in your browser. Use the phone controls to open Clock on my spare Android. Tell me which tab is selected.

Pickle has been tested on a paired Android phone. The Muse and dots instructions use their documented browser features.

You can give the next task in the same chat. For example, ask the agent to open your blog and save a draft. Pocket Worker returns protected transactions and account authorization to the owner. To revoke the link, choose **Manage connections → Disconnect link**. [Direct-control protocol](relay-server/protocol.md)

### Owner confirmation

On the spare Android phone, open **Pocket Worker → Settings → Owner confirmation**. This setting applies to direct control from every connected browser and agent. Only someone using the spare phone can change it.

- **On by default.** Direct control stops at ordinary prompts such as **Confirm** and **Submit**. Viewing benefits and collecting free points can continue. A Naver Pay button such as `10원 적립 혜택보기` can be selected from the control list or tapped on the screen preview.
- **Tapping a benefit in the preview.** If the benefit has no entry in the control list, open **View current phone screen** and select it in the picture. Separate balance and conditional offer labels no longer block their entire group. If a tap is refused because the amount is unclear, Pocket Worker sends no tap and leaves the session open. Read the new screen before choosing another action. The status includes the check stage (`PREVIEW` or `LIVE`), reason, view class and bounds. It omits the amount and the original text.
- **Off.** Connected agents can respond to ordinary prompts and submit forms on your behalf. This choice persists across restarts. Turn it back on at any time.
- **Always handled on the phone.** Complete sign-in, payments, transfers, spending points and permission changes yourself. A reward offer that requires a purchase or sign-in still stops. If the target changes or the phone cannot verify the screen, read the screen again.

#### Continue after a blocked tap or a failed launch

- **No tap sent · PREVIEW/PROTECTED** means the phone rejected a tap before sending it. With **JOB_STATUS** still **RUNNING**, pick another button on the refreshed screen. This also covers the bottom payment tab in the button list. A protected screen or a change to a sensitive action during the final check can still stop control.
- **Open app** can take a few seconds. If the phone cannot confirm the app stayed open, check the current screen, then retry or choose another app in the same session. Pocket Worker does not retry a failed direct launch automatically.
- Check **WORKER_VERSION** in the controller. These fixes require **0.1.0-beta.36** or later on the spare phone. If the version is missing, install the APK over the existing app, reconnect and refresh the controller.

#### If the phone picture changes or disappears

- **View current phone screen** keeps the same space while loading. Wait for the new picture, then choose a point inside it. Blank margins ignore taps. If the phone rotates, choose the position again.
- If a link opens Chrome during capture, the controller removes the previous app’s buttons and requests a picture of the new app once. Check **CURRENT_SCREEN** before choosing a new position. A second switch requires a fresh picture request.
- **Secure window** means capture was blocked. **Possible security popup** means capture failed and Pocket Worker detected a warning such as a debugging alert. Previous controls disappear. Check the spare phone, then select **Read phone screen again**. An ordinary capture error has a separate message.

#### Free rewards on Android 13 and later

If a button is missing or only the amount appears, select **View current phone screen** and tap the reward card. Keep owner confirmation on. For example, a label such as `N 클릭 15원 혜택보기` identifies a click reward. When accessibility information is insufficient, the phone can read the selected area using Korean optical character recognition (OCR).

- Select the green **클릭** button in the row marked **클릭하고 15원 받기**. The phone checks both lines of a grouped row and its accessibility labels. It requires a single consistent **1–100 won** reward. A price alone, conflicting amounts, spending, transfers and sign-up offers do not qualify.
- A **코인 15원** badge can match **혜택보기**, **확인하기**, **클릭** or **보러가기** in the same row. For **확인하기**, the phone looks for the row’s reward separately from ad text such as **54%** or **N페이 최대 1.5만원**. The heading alone never qualifies. **알림받기 추가 혜택** can be an informational heading. Requests to enable notifications or accept terms remain protected.
- On a benefits screen, the phone can match **쿠폰** (coupon), **코인** (coin) or **보러가기** (view offer) with a single 1–100 won amount on the same card. Purchase, insurance and sign-up offers are excluded. When the artwork changes, the phone can read the card once more and checks the new picture before tapping.
- The phone distinguishes **구매하면 … 혜택보기** (view offer details) from a purchase button on a benefits list. A purchase condition does not establish a free reward. If **쿠폰 15원** appears as a generic confirmation, tap the card in the preview. The phone checks the selected card and excludes adjacent amounts.
- Aim at the center of the popup’s X or choose **닫기** (close), **취소** (cancel) or **다시 보지 않기** (do not show again). Recognized dismissal controls do not require a reward amount. The last option changes which popups you will see later.
- **Check `CURRENT_ACTION` for the latest result.** While the phone is confirming the new action, a previous rejection stays in the timeline. If the result takes longer than expected, refresh the screen status before tapping again.
- If you see **No tap sent** and `RUNNING`, stay in the same session. Select a different button or request a new picture. `PREVIEW/AMOUNT/OCR` means the phone could not confirm the reward. `LIVE/AMOUNT` means the final check failed. The old tap is never replayed. A protected payment, sign-in or private-data screen can still stop direct control.
- The Android app briefly keeps candidate rows in memory with the preview. It runs the bundled [Google ML Kit Korean recognizer](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) on the device. The relay receives the usual requested preview. No separate crop or OCR text is uploaded. Google receives SDK usage and performance metrics as described in the [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

**When the title is filled but the body is missing (Android 13+).** Ask the agent to keep the existing title and choose the body position. You can follow the same steps in your personal controller.

1. Open **Tap the phone screen → Choose post body position** to see a picture of the current app.
2. Click the first line of the body, check the marker, then select **Type body at selected position**. The phone checks the chosen location and types through Android’s active keyboard connection. If the title and body share one keyboard connection, the phone can tap the title and then the chosen line to check which field receives typing. It compares the keyboard text with the title on the phone. A draft that stopped before insertion stays in the same browser tab. If the phone sends the text and the editor does not confirm the result, use **View current phone screen** in the same session to inspect the draft before sending anything else.
3. If the location changed, use **View current phone screen** to get a fresh picture and choose the line again. If the phone already sent the text and could not verify it, check the draft before retrying.

**Taking a break.** A reusable agent link keeps the same session across pauses and Wi-Fi reconnects. Reopen the link or reload the same tab to continue. **Mark task complete** leaves the session ready for the next request. **Stop direct control** ends the job. **Manage connections → Disconnect link** also revokes the link. If a tap or edit was interrupted, inspect its result on the fresh screen before repeating it.

**If body input says the editor is covered.** The phone checks whether a control is an ancestor of the selected paragraph. If another control or window covers the input point, the controller’s timeline shows the blocking class and its screen bounds in pixels. The spare phone’s **Developer logs** show the full class name and `bounds=[left,top][right,bottom]`. These diagnostics contain no field text or draft content.

**Reddit and Chrome.** Open **View current phone screen** for a scaled picture with the same proportions as the phone display. Click the desired spot in the picture, including an unlisted search bar or create button. The phone taps that spot once, even if an ad repaints. After an app switch, rotation, popup or major layout change, open a fresh picture. On a custom editor with no listed body field, choose **Choose post body position**, click the body line, enter your text and press **Type body at selected position**. Android 13+ must expose a text keyboard connection for that editor. In Chrome, focus the address bar, enter a URL or query, then press **Send Enter / Go / Search** when it appears.

For ordinary app controls choose **Tap an app control** and click the picture. The phone sends the active app picture on request. Relay forwards it without storing pixels in SQLite.

<a id="long-post"></a>

### Send a long post

Paste your draft into **Post body** in the direct controller used by you or your agent. The counter shows how much fits in one send. If the draft exceeds 2,000, the field keeps everything you pasted, shows the excess and enables sending again when the text fits. Some emoji count as two or more units.

For example, to send 2,500 letters, keep a copy of the full draft. Send the first 2,000 or stop at an earlier paragraph break. Check that the phone shows the first part and the cursor is at its end, then send the rest. To get the counter, copy any unsent text and reload the controller page. If you host your own relay, deploy the latest `relay-server` first. The counter works with Android beta 25 and later.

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

- **Watch live.** Open **Settings → Live video for the owner** on the spare phone, accept the Android capture prompt, then choose **Watch live** in your personal administrator dashboard. The live player is view-only. To tap or type, the agent uses the direct controller and can request a screen image while video sharing is off.
- **On-device AI.** A browser agent uses its own AI. For jobs handled by the spare phone’s AI, save an OpenAI or Gemini API key and model under **Settings → On-device AI API settings**.
- **Custom GPT Actions.** Import `https://YOUR-RELAY/openapi.yaml` in the GPT editor. Select OAuth, set the same `GPT_CLIENT_ID` and `GPT_CLIENT_SECRET` on the relay and in the editor, use your relay’s `/oauth/authorize` and `/oauth/token`, and enter `devices.read commands.read commands.write approvals.write`. Register the exact callback shown by the editor at `/setup/gpt`. Ask the GPT to list your devices, then try “Open Clock.” [Action schema](relay-server/openapi.yaml) · [Actions authentication](https://developers.openai.com/api/docs/actions/authentication)

## Troubleshooting

| Symptom | First check |
| --- | --- |
| Cloudflare error 10034 or missing relay address | Verify the deploying account’s email and retry. In Workers & Pages configure **Your subdomain** and enable the Worker’s route under **Settings → Domains & Routes**. [workers.dev setup](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/) |
| The Accessibility switch is gray or unavailable | Follow the steps for your phone, including returning to the service switch after granting the restricted setting. [Accessibility setup](#access-help) |
| The pairing code expired | Request a new code on the spare phone and enter it on the same relay. |
| Pairing succeeded but the controller shows `OFFLINE` | Check the spare phone’s connection message. If you paused it, tap **Resume remote control**. Otherwise open **Developer logs** and use the table below. |

### When the spare phone keeps reconnecting

Pairing registers the phone over HTTPS. The controller shows it online once the separate WebSocket connection opens. Install the update over the existing app to keep the pairing.

| What the log shows | What to do |
| --- | --- |
| `HANDSHAKE` followed by `HTTP 101` on a later attempt | The connection recovered. Refresh the controller once. |
| `AUTH` with `HTTP 401` or `close=1008 reason=device revoked` | The phone needs a new pairing. Open the web controller step on the phone and get a new code. |
| `HANDSHAKE` with `HTTP 401` or `403` | The phone tries one credential refresh. If access is still denied, follow the phone’s message. For persistent 403 errors, check relay access rules and the network. |
| `close=4001 reason=session replaced` | A second connection took over. Close the other session before retrying on this phone. |
| `UnknownHostException`, `SocketTimeoutException` or `SOCKET` followed by a disconnect | Check the relay address and compare Wi-Fi with mobile data. `CELLULAR` includes 5G. A network change wakes the retry timer unless the server requested a delay. |

For a bug report, select just the failed attempt and its retry line. Hide the host if it is private. Never share tokens, pairing codes or sign-in links.

<details>
<summary><strong>Architecture, quotas and developer setup</strong></summary>

```mermaid
flowchart LR
  Browser["Personal browser / PWA"] --> Relay["Cloudflare Worker"]
  Agent["Browser agent / private control link"] --> Relay
  GPT["Custom GPT Actions"] --> Relay
  Relay --> DO["Owner-scoped SQLite Durable Object"]
  DO <-->|Hibernating WebSocket| Phone["Spare Android · AccessibilityService"]
  Phone --> Apps["Native apps and editors"]
  Phone -->|Optional model calls| LLM["OpenAI / Gemini"]
```

New time-limited direct sessions support **50 steps** with beta 31 or later and an updated relay. Model jobs and older clients retain 20 steps. Both have a 15-minute limit. Direct control through a reusable whole-phone operator link has no job, step or idle time limit. Coordinates expire after 90 seconds and can be selected again in the same session. Model-job approvals bind to the observed action and expire after 180 seconds. The relay reports estimated usage and GPT calls through `/status`, rolls over its counters at UTC midnight and removes terminal jobs after 24 hours. It keeps bounded summaries and uses WebSocket auto-response for keepalives. Raw screenshots and full UI trees stay out of SQLite. [Protocol](relay-server/protocol.md) · [Cloudflare quotas](https://developers.cloudflare.com/durable-objects/platform/pricing/)

| Component | Build or test from its directory |
| --- | --- |
| [Android worker](android-agent/) | JDK 17 or 21, Android SDK 36.1, Build Tools 36.0.0. Run `./gradlew :app:assembleDebug :app:testDebugUnitTest` (Windows uses `gradlew.bat`). |
| [Relay and PWA](relay-server/) | Node 22.12+. Run `npm ci`, then `npm test`. Use `npm run dev` for local Wrangler. |
| Android device tests | Use a disposable emulator with Accessibility enabled. Build with `-PpocketWorkerInstrumentFixture=true`, then run instrumentation with the `pocketWorkerDisposable=true` argument. |

From `android-agent`, `./gradlew :app:assembleRelease` builds the system-language edition. Add `-PpocketWorkerInitialLanguage=en` for the English-first edition. Both use the same application ID and should be signed with the same release key for in-place updates.

A release build can prefill a self-hosted relay using `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`. Physical phones, third-party editors and overnight battery management can behave differently from the fixtures.

</details>

## License and use

AGPL-3.0-only. Use the project for personal research and automation on devices and accounts you control. Follow your apps’ and providers’ terms, including any terms that apply to browser-session access. You are responsible for the actions you authorize. [License](LICENSE) · [Third-party notices](NOTICE) · [Funding](.github/FUNDING.yml)
