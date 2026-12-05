[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

피클에 말하거나 웹에서 버튼을 누르면 **Android 공기계**에서 네이버 같은 실제 앱이 동작합니다. **APK는 공기계 한 대에 설치하세요.** 평소 쓰는 폰과 PC에서는 브라우저를 엽니다.

| 역할 | 지원 기기 |
| --- | --- |
| 앱을 실행할 공기계 | Android 10 이상, Wi-Fi, Pocket Worker APK |
| 내 폰 또는 PC | iPhone·iPad의 Safari와 홈 화면 웹앱, Android 브라우저, PC 브라우저 |
| 선택할 수 있는 AI | 비공개 링크로 연결한 피클·Muse·Operator/dot, 또는 Actions를 설정한 ChatGPT |

**이미 연결해서 쓰고 있다면** 공기계에 베타 17 APK를 덮어 설치하세요. 세션이 꺼졌으면 시작한 뒤, 피클이나 웹에서 원래 쓰던 링크를 다시 열면 됩니다. [베타 17 APK 받기](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.17/pocket-worker-v0.1.0-beta.17.apk) · [릴리스 안내와 파일 검증값](https://github.com/Change03/pocket-worker/releases/tag/v0.1.0-beta.17)

## 처음 쓰는 사람을 위한 세 단계

### 1. 내 폰이나 PC에서 연결 사이트 열기

이 사이트를 **Relay**라고 부릅니다. 이미 주소를 받았다면 그 주소를 여세요. 공기계에 이미 6자리 코드가 떠 있으면 **3단계**로 가세요.

직접 사이트를 만들려면 Cloudflare 무료 계정의 이메일을 인증하고 아래 배포 버튼을 누르세요. GitHub를 연결한 뒤 `SETUP_CODE` 칸에 20자 이상의 비밀 코드를 정해 보관하세요. 배포 후 생긴 `workers.dev` 주소에서 그 코드를 한 번 입력하고 12자 이상의 관리자 비밀번호를 정하세요. 관리자 화면에 **공기계 등록** QR이 나타납니다. 이메일 수신과 배포에는 추가 시간이 걸릴 수 있습니다.

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

공개 배포 버튼은 공개 저장소에서 동작합니다. 비공개인 동안에는 저장소 접근 권한이 있는 계정으로 Cloudflare에서 GitHub 저장소를 가져오고 루트 폴더를 `relay-server`로 지정하세요. 비공개 APK 다운로드에도 GitHub 저장소 접근 권한이 필요합니다. [Cloudflare 배포 버튼 안내](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

### 2. Android 공기계 준비하기

1. 공기계에 APK를 설치하세요. 앱에서 **컨트롤러 QR 스캔**을 누르고 **웹 관리자 화면에 뜬 등록 QR**을 읽으세요. 주소 입력과 기기 등록이 한 번에 끝납니다. 이미 등록한 공기계라면 기존 연결을 사용하세요.
2. 앱의 **접근성 권한**을 누르고 Android 설정에서 **Pocket Worker 기기 제어**를 켠 뒤 돌아오세요.
3. **공기계 세션 시작 → 허용하고 세션 시작**을 누르세요. Wi-Fi에 연결된 상태에서 **온라인** 표시가 보이면 준비된 것입니다. 피클과 웹 직접 제어에는 기기 등록과 접근성 권한이면 충분합니다. 공기계 자체 AI에 자연어 명령을 맡길 때만 모델을 설정하세요.

### 3. 웹에서 직접 누르거나 피클에 말하기

| 하고 싶은 일 | 연결 순서 |
| --- | --- |
| 내가 웹에서 조작하기 | 공기계의 **웹 컨트롤러 연결**에서 페어링 코드를 띄우세요. 다른 폰이나 PC의 브라우저에서 Relay를 열고 **기기 코드로 로그인**을 누르세요. 6자리를 입력한 뒤 두 화면의 문구가 같으면 공기계에서 **웹 연결 확인**을 누르세요. 온라인 기기가 한 대면 바로 직접 제어 화면이 열립니다. |
| 피클이 조작하게 하기 | **웹 관리자 화면**에서 공기계를 고르고 **피클 연결 링크 복사**를 누르세요. 비공개 링크를 피클에 한 번 보낸 뒤 원하는 작업을 피클 채팅에 말하세요. |
| iPhone 홈 화면에 추가하기 | Safari에서 사이트를 열고 **공유 → 홈 화면에 추가**를 누르세요. |

**웹에 뜬 QR은 공기계 카메라로** 읽습니다. **공기계에 뜬 QR이나 6자리 코드는 브라우저 로그인용**입니다. 페어링 코드는 5분간 유효합니다. 만료되면 공기계에서 **새 페어링 코드 받기**를 누르세요. 브라우저의 연결 기기를 바꾸려면 Relay 주소 뒤에 `/?pair=1`을, 관리자 화면을 다시 열려면 `/?manage=1`을 붙이세요.

## Using with External Cloud Agents (Pickle, Muse, Operator/dot)

피클에 **“네이버 블로그를 열고 제목은 ‘첫 테스트’, 본문은 ‘본문도 들어갔어요’로 써서 임시 저장해 줘”**라고 말해 보세요. 피클이 공기계의 현재 화면에서 항목을 누르고 입력합니다. 일반 글의 **등록**까지 지시했다면 Pocket Worker에서 별도 승인을 묻지 않습니다. 송금 확정이나 계정 인증처럼 보호된 작업에서는 직접 제어가 중지됩니다. 외부 AI의 연결은 관리자 화면의 **연결 관리 → 연결 끊기**에서 폐기할 수 있습니다. [직접 제어 권한과 사용 한도](relay-server/protocol.md)

**본문 입력.** Android 13 이상에서는 글쓰기 화면에 제목만 보여도 피클이 **텍스트 입력 → 본문 입력**을 사용할 수 있습니다. 공기계가 본문 입력칸과 안내 문구의 실제 위치를 찾고, 제목 키보드에 **다음**이 있으면 그 기능도 사용합니다. 키보드가 연결되지 않아도 공기계가 포커스를 확인한 빈 기본 입력칸에는 본문을 넣을 수 있습니다. 이 방식은 기존 본문을 덮어쓰지 않습니다. 본문을 입력하기 전에 멈췄다면 컨트롤러에서 이유를 확인하고 같은 탭에서 문구를 다시 사용할 수 있습니다. ‘본문 입력을 보냈지만 결과를 확인할 수 없습니다’가 뜨면 다시 보내기 전에 초안을 확인하세요.

## 공기계 화면이 꺼질 때

| 상황 | 확인할 설정 |
| --- | --- |
| 다른 앱을 조작하는 동안 화면이 저절로 꺼짐 | 공기계의 **화면 및 배터리 → 작업 중 화면 유지**를 켜세요. 기본값은 켜짐입니다. 새 작업을 받거나 진행 중인 작업에 화면이 필요할 때 잠금 인증이 필요 없는 공기계를 깨웁니다. |
| 충전기에 꽂아 두고 다음 작업을 기다림 | **화면 및 배터리 → 충전 대기 설정 열기**에서 개발자 옵션의 **충전 중 화면 켜짐 유지**를 켜세요. 개발자 옵션이 없으면 **휴대전화 정보**(갤럭시는 **소프트웨어 정보**)의 **빌드번호**를 7번 누르세요. |
| 작업 중 전원 버튼을 누름 | 화면이 꺼졌다가 다음 조작을 위해 다시 켜집니다. 같은 작업에서 이어가므로 피클에 명령을 다시 보낼 필요가 없습니다. 작업을 끝내려면 공기계 알림에서 **정지**를 누르세요. |
| Android가 PIN·패턴·생체 인증을 요구함 | 공기계에서 잠금을 풀면 유효 시간이 남은 작업이 현재 화면에서 이어집니다. |
| 장시간 충전 중이거나 온라인 연결이 자주 끊김 | 공기계가 지원하면 배터리 보호에서 80% 충전 제한을 선택하세요. 대기 화면에서 충전량과 온도를 확인하고, 연결이 끊기면 배터리 최적화 설정도 확인하세요. |

작업이 끝나면 Pocket Worker가 잡고 있던 화면 유지 잠금이 해제됩니다. 제조사와 Android 버전에 따라 설정 이름이 조금씩 다릅니다. [Android 전원 관리](https://developer.android.com/reference/android/os/PowerManager) · [충전 중 화면 유지 설정](https://developer.android.com/studio/debug/dev-options)

## 실시간 영상과 AI 옵션

- **화면을 영상으로 보기.** 공기계에서 **실시간 화면 → 화면 공유**를 누르고 Android 캡처 요청을 확인하세요. 개인 웹 관리자 화면에서 공기계를 선택하고 **실시간으로 보기**를 누르세요. 영상은 WebRTC로 전송됩니다. 공기계가 잠기거나 공유를 중지하면 영상도 끝납니다. 피클 전용 화면에는 조작 항목이 표시됩니다.
- **공기계에서 AI 실행하기.** 모델 설정에서 지원 계정의 ChatGPT 로그인을 사용하거나 OpenAI·Gemini API 키와 모델을 입력하세요. 자격 정보는 Android Keystore로 보호하며 요청은 공기계에서 선택한 제공자로 전송합니다. ChatGPT 플랜 사용 가능 여부는 계정 및 클라이언트 자격에 따릅니다. [OpenAI 연동 안내](https://developers.openai.com/siwc/quickstart)
- **ChatGPT Custom Action 연결하기.** GPT 편집기의 Actions에서 `https://내-Relay-주소/openapi.yaml`을 가져오세요. OAuth를 선택하고 Relay와 GPT 편집기에 같은 `GPT_CLIENT_ID`와 `GPT_CLIENT_SECRET`을 설정하세요. 인증·토큰 주소는 Relay의 `/oauth/authorize`와 `/oauth/token`, 범위는 `devices.read commands.read commands.write approvals.write`입니다. 편집기에 표시된 콜백 주소를 Relay의 `/setup/gpt`에 등록한 뒤 “연결된 기기 보여줘”, “네이버 열어줘”로 확인하세요. [OpenAPI 명세](relay-server/openapi.yaml) · [Actions 인증](https://developers.openai.com/api/docs/actions/authentication)

## 자주 막히는 곳

| 증상 | 먼저 해 볼 일 |
| --- | --- |
| Cloudflare 오류 10034 또는 접속 주소가 없음 | 배포 계정의 이메일을 인증하고 다시 시도하세요. Workers & Pages의 **Your subdomain**에서 주소를 만든 뒤 Worker의 **Settings → Domains & Routes**에서 경로를 켜세요. [workers.dev 설정](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/) |
| Android 13 이상에서 접근성 스위치가 회색 | 앱의 **접근성 권한 → 스위치가 안 눌리나요? → 앱 정보**로 가세요. 신뢰하는 APK라면 **⋮ → 제한된 설정 허용**을 선택한 뒤 접근성으로 돌아오세요. 업무용 기기는 관리자 정책이 적용될 수 있습니다. [Android 제한된 설정 안내](https://support.google.com/android/answer/12623953) |
| 코드가 만료됐거나 공기계가 오프라인 | 공기계에서 새 코드를 받으세요. 두 기기의 Relay 주소가 같은지 확인하고 **연결 테스트**, 공기계 세션, Wi-Fi 순서로 확인하세요. |
| ChatGPT 로그인 뒤 127.0.0.1이 보임 | 공기계에서 **Pocket Worker로 돌아가기**를 눌러 앱에 **ChatGPT 플랜 연결됨**이 뜨는지 확인하세요. 코드 교환 오류라면 **연결 확인** 후 같은 공기계에서 다시 로그인하세요. |

<details>
<summary><strong>개발자용 구조·한도·빌드</strong></summary>

```mermaid
flowchart LR
  Web["내 폰·PC 웹 / PWA"] --> Relay["Cloudflare Worker"]
  Pickle["피클 등 외부 AI"] --> Relay
  GPT["ChatGPT Actions"] --> Relay
  Relay --> DO["소유자별 SQLite Durable Object"]
  DO <-->|Hibernating WebSocket| Phone["Android 공기계 · 접근성 서비스"]
  Phone --> Apps["네이티브 앱과 편집기"]
  Phone -->|선택한 모델 호출| LLM["ChatGPT 플랜 / OpenAI / Gemini"]
```

작업 한도는 20단계·15분입니다. 공기계 모델 작업에서 승인이 필요한 경우 관찰한 동작에만 유효하고 180초 후에 만료됩니다. Relay의 `/status`는 사용량 추정치와 GPT 호출 수를 반환합니다. 일일 카운터는 한국 시간 오전 9시(UTC 00:00)에 바뀌고 종료 작업은 24시간 후 정리됩니다. WebSocket 자동 응답을 사용하며 SQLite에는 제한된 요약만 저장합니다. [프로토콜 및 자체 배포](relay-server/protocol.md) · [Cloudflare 사용 한도](https://developers.cloudflare.com/durable-objects/platform/pricing/)

| 구성 요소 | 해당 폴더에서 빌드·검증 |
| --- | --- |
| [Android 공기계 APK](android-agent/) | JDK 17 또는 21, Android SDK 36.1, Build Tools 36.0.0. `./gradlew :app:assembleDebug :app:testDebugUnitTest`를 실행하세요. Windows에서는 `gradlew.bat`를 사용합니다. |
| [Relay 및 웹](relay-server/) | Node 22.12 이상에서 `npm ci`, `npm test` 순서로 실행하세요. 로컬 서버는 `npm run dev`로 엽니다. |
| Android 기기 테스트 | 전용 에뮬레이터에서 접근성을 켜세요. `-PpocketWorkerInstrumentFixture=true`로 빌드하고 `pocketWorkerDisposable=true` 인자를 전달해 계측 테스트를 실행하세요. |

자체 배포 APK의 기본 주소는 `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`로 지정할 수 있습니다. 실제 기기의 절전 정책과 서드파티 앱 편집기 동작은 테스트 환경과 다를 수 있습니다.

</details>

## 라이선스와 이용 책임

AGPL-3.0-only입니다. 본인이 제어하는 기기와 계정에서 개인 연구·자동화 목적으로 사용하세요. 브라우저 세션을 포함해 이용하는 앱과 모델 제공자의 약관을 준수하고 승인한 작업 결과를 확인하세요. [라이선스](LICENSE) · [서드파티 고지](NOTICE) · [후원](.github/FUNDING.yml)
