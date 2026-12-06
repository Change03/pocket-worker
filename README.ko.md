[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

피클에 말하거나 웹에서 버튼을 누르면 **Android 공기계**에서 네이버 같은 실제 앱이 동작합니다. **APK는 공기계 한 대에 설치하세요.** 평소 쓰는 폰과 PC에서는 브라우저를 엽니다.

| 역할 | 지원 기기 |
| --- | --- |
| 앱을 실행할 공기계 | Android 10 이상, Wi-Fi, Pocket Worker APK |
| 내 폰 또는 PC | iPhone·iPad의 Safari와 홈 화면 웹앱, Android 브라우저, PC 브라우저 |
| 선택할 수 있는 AI | 비공개 링크로 연결한 피클·Muse·Operator/dot, 또는 Actions를 설정한 ChatGPT |

**이미 연결해서 쓰고 있다면** 공기계에 베타 21 APK를 덮어 설치하세요. 앱을 한 번 열고 피클이나 웹에서 기존 링크를 사용하세요. [베타 21 APK 받기](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.21/pocket-worker-v0.1.0-beta.21.apk) · [릴리스 안내와 파일 검증값](https://github.com/Change03/pocket-worker/releases/tag/v0.1.0-beta.21)

## 처음 쓰는 사람을 위한 세 단계

### 1. 내 폰이나 PC에서 연결 사이트 열기

이 사이트를 **Relay**라고 부릅니다. 이미 주소를 받았다면 그 주소를 여세요. 공기계에 이미 6자리 코드가 떠 있으면 **3단계**로 가세요.

직접 사이트를 만들려면 Cloudflare 무료 계정의 이메일을 인증하고 아래 배포 버튼을 누르세요. GitHub를 연결한 뒤 `SETUP_CODE` 칸에 20자 이상의 비밀 코드를 정해 보관하세요. 배포 후 생긴 `workers.dev` 주소에서 그 코드를 한 번 입력하고 12자 이상의 관리자 비밀번호를 정하세요. 관리자 화면에 **공기계 등록** QR이 나타납니다. 이메일 수신과 배포에는 추가 시간이 걸릴 수 있습니다.

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

공개 배포 버튼은 공개 저장소에서 동작합니다. 비공개인 동안에는 저장소 접근 권한이 있는 계정으로 Cloudflare에서 GitHub 저장소를 가져오고 루트 폴더를 `relay-server`로 지정하세요. 비공개 APK 다운로드에도 GitHub 저장소 접근 권한이 필요합니다. [Cloudflare 배포 버튼 안내](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

### 2. Android 공기계 준비하기

1. 공기계에 APK를 설치하세요. 앱에서 **컨트롤러 QR 스캔**을 누르고 **웹 관리자 화면에 뜬 등록 QR**을 읽으세요. 주소 입력과 기기 등록이 한 번에 끝납니다. 이미 등록한 공기계라면 기존 연결을 사용하세요.
2. 앱의 **접근성 권한**을 누르고 Android 설정에서 **Pocket Worker 기기 제어**를 켠 뒤 돌아오세요.
3. 앱으로 돌아오면 연결이 자동으로 시작됩니다. **온라인**이 뜨면 피클에서 바로 작업을 요청하세요. 직접 멈췄을 때만 **원격 조작 재개**를 누릅니다.

### 3. 웹에서 직접 누르거나 피클에 말하기

| 하고 싶은 일 | 연결 순서 |
| --- | --- |
| 내가 웹에서 조작하기 | 공기계의 **웹 컨트롤러 연결**에서 페어링 코드를 띄우세요. 다른 폰이나 PC의 브라우저에서 Relay를 열고 **기기 코드로 로그인**을 누르세요. 6자리를 입력한 뒤 두 화면의 문구가 같으면 공기계에서 **웹 연결 확인**을 누르세요. 온라인 기기가 한 대면 바로 직접 제어 화면이 열립니다. |
| 피클이 조작하게 하기 | **웹 관리자 화면**에서 공기계를 고르고 **피클 연결 링크 복사**를 누르세요. 비공개 링크를 피클에 한 번 보낸 뒤 원하는 작업을 피클 채팅에 말하세요. |
| iPhone 홈 화면에 추가하기 | Safari에서 사이트를 열고 **공유 → 홈 화면에 추가**를 누르세요. |

**웹에 뜬 QR은 공기계 카메라로** 읽습니다. **공기계에 뜬 QR이나 6자리 코드는 브라우저 로그인용**입니다. 페어링 코드는 5분간 유효합니다. 만료되면 공기계에서 **새 페어링 코드 받기**를 누르세요. 브라우저의 연결 기기를 바꾸려면 Relay 주소 뒤에 `/?pair=1`을, 관리자 화면을 다시 열려면 `/?manage=1`을 붙이세요.

## Using with External Cloud Agents (Pickle, Muse, Operator/dot)

피클에 **“네이버 블로그를 열고 제목은 ‘첫 테스트’, 본문은 ‘본문도 들어갔어요’로 써서 임시 저장해 줘”**라고 말해 보세요. 피클이 공기계의 현재 화면에서 항목을 누르고 입력합니다. 일반 글의 **등록**까지 지시했다면 Pocket Worker에서 별도 승인을 묻지 않습니다. 송금 확정이나 계정 인증처럼 보호된 작업에서는 직접 제어가 중지됩니다. 외부 AI의 연결은 관리자 화면의 **연결 관리 → 연결 끊기**에서 폐기할 수 있습니다. [직접 제어 권한과 사용 한도](relay-server/protocol.md)

**제목은 들어갔는데 본문을 못 찾을 때 (Android 13 이상).** 피클에 “기존 제목은 그대로 두고 본문 위치를 골라 입력해 줘”라고 하세요. 피클과 개인 컨트롤러에서 같은 순서로 조작할 수 있습니다.

1. **화면에서 직접 누르기 → 본문 위치 선택**을 엽니다. 공기계의 현재 앱 화면이 한 장 표시됩니다.
2. 그림에서 본문 첫 줄을 누릅니다. 표시된 위치를 보고 **선택한 위치에 본문 입력**을 누르면 공기계가 선택한 위치를 확인하고 안드로이드 키보드로 입력합니다. 제목과 본문이 키보드를 공유하면 공기계가 제목과 선택한 줄을 차례로 눌러 입력 대상을 확인합니다. 제목과 키보드 내용의 비교는 공기계에서만 이뤄집니다. 입력 전에 멈췄던 문구는 같은 탭에 남아 있습니다. 본문을 한 번 보냈는데 편집기가 내용을 되돌려주지 않으면, 피클이 같은 작업에서 **현재 공기계 화면 보기**로 초안을 확인할 수 있습니다.
3. 위치가 바뀌었다면 **현재 공기계 화면 보기**로 새 그림을 받아 위치를 다시 고릅니다. 이미 보낸 본문의 확인만 실패한 경우에는 초안에서 결과를 확인하세요.

연결이 잠깐 끊기면 작업 기한 안에서 같은 세션이 공기계를 기다립니다. 다시 연결되면 새 화면을 사용하세요. 직전 입력이나 클릭을 이미 보냈다면 결과를 확인한 뒤 이어가세요. 피클에서 **화면 상태 새로고침**으로 확인할 수 있습니다.

일반 버튼은 **화면 항목 누르기**에서 그림을 눌러 선택할 수 있습니다. 공기계는 요청된 앱 화면만 전송하며, Relay는 이미지를 SQLite에 저장하지 않습니다.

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

- **내 폰에서 실시간 영상 보기.** 개인용 실시간 영상은 공기계의 **설정 → 내 폰에서 실시간 영상 보기**에서 켭니다. Android에서 화면 공유를 허용한 뒤, 관리자 웹에서 **실시간으로 보기**를 선택하세요. 피클의 화면 한 장 보기와 본문 입력은 영상 공유를 꺼 둔 상태에서도 동작합니다.
- **공기계 자체 AI 실행.** 피클은 자체 모델을 사용합니다. 공기계 자체 모델에 맡길 때만 **설정 → 공기계 자체 AI용 API 설정**에서 OpenAI 또는 Gemini 키와 모델을 저장하세요.
- **ChatGPT Custom Action 연결하기.** GPT 편집기의 Actions에서 `https://내-Relay-주소/openapi.yaml`을 가져오세요. OAuth를 선택하고 Relay와 GPT 편집기에 같은 `GPT_CLIENT_ID`와 `GPT_CLIENT_SECRET`을 설정하세요. 인증·토큰 주소는 Relay의 `/oauth/authorize`와 `/oauth/token`, 범위는 `devices.read commands.read commands.write approvals.write`입니다. 편집기에 표시된 콜백 주소를 Relay의 `/setup/gpt`에 등록한 뒤 “연결된 기기 보여줘”, “네이버 열어줘”로 확인하세요. [OpenAPI 명세](relay-server/openapi.yaml) · [Actions 인증](https://developers.openai.com/api/docs/actions/authentication)

## 자주 막히는 곳

| 증상 | 먼저 해 볼 일 |
| --- | --- |
| Cloudflare 오류 10034 또는 접속 주소가 없음 | 배포 계정의 이메일을 인증하고 다시 시도하세요. Workers & Pages의 **Your subdomain**에서 주소를 만든 뒤 Worker의 **Settings → Domains & Routes**에서 경로를 켜세요. [workers.dev 설정](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/) |
| Android 13 이상에서 접근성 스위치가 회색 | 앱의 **접근성 권한 → 스위치가 안 눌리나요? → 앱 정보**로 가세요. 신뢰하는 APK라면 **⋮ → 제한된 설정 허용**을 선택한 뒤 접근성으로 돌아오세요. 업무용 기기는 관리자 정책이 적용될 수 있습니다. [Android 제한된 설정 안내](https://support.google.com/android/answer/12623953) |
| 코드가 만료됐거나 공기계가 오프라인 | 공기계에서 새 코드를 받으세요. 두 기기의 Relay 주소가 같은지 확인하고 **연결 테스트**와 Wi-Fi를 확인하세요. 원격 조작을 직접 멈췄다면 **원격 조작 재개**를 누르세요. |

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
  Phone -->|선택한 모델 호출| LLM["OpenAI / Gemini"]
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
