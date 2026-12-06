[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

피클에 말하거나 웹에서 버튼을 누르면 **Android 공기계**에서 네이버 같은 실제 앱이 동작합니다. **APK는 공기계 한 대에 설치하세요.** 평소 쓰는 폰과 PC에서는 브라우저를 엽니다.

| 역할 | 지원 기기 |
| --- | --- |
| 앱을 실행할 공기계 | Android 10 이상, Wi-Fi, Pocket Worker APK |
| 내 폰 또는 PC | iPhone·iPad의 Safari와 홈 화면 웹앱, Android 브라우저, PC 브라우저 |
| 선택할 수 있는 AI | 비공개 링크로 연결한 피클·Muse·Operator/dot, 또는 Actions를 설정한 ChatGPT |

## 공기계용 APK 다운로드

| 어떻게 시작할까요? | 다운로드 |
| --- | --- |
| 공기계 언어에 맞춰 시작합니다. 한국어 폰은 한국어로, 영어 폰은 영어로 열립니다. | [기본 APK](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.22/pocket-worker-v0.1.0-beta.22.apk) |
| 한국어 폰에서도 처음부터 영어로 열립니다. | [영어판 APK](https://github.com/Change03/pocket-worker/releases/download/v0.1.0-beta.22/pocket-worker-v0.1.0-beta.22-en.apk) |

두 파일 중 하나를 고르세요. 기능은 같고 두 파일 모두 영어와 한국어를 지원합니다. 이미 페어링했다면 기존 앱 위에 **업데이트**한 뒤 한 번 여세요. 피클은 기존 연결 링크를 그대로 사용합니다. 영어판에서 한국어나 시스템 언어로 바꾼 뒤 영어판을 업데이트해도 그 선택이 유지됩니다.

Pocket Worker의 Android 앱 배포처는 GitHub Releases입니다. 공기계의 브라우저에서 이 비공개 저장소에 접근할 수 있는 GitHub 계정으로 로그인하세요. 릴리스의 **Assets**를 펼치고 선택한 `.apk` 파일을 누르세요. 파일명이 `-en.apk`로 끝나면 영어판입니다. 같은 곳의 `SHA256SUMS.txt`에서 각 파일의 검증값을 확인할 수 있습니다. [릴리스 파일과 검증값](https://github.com/Change03/pocket-worker/releases/tag/v0.1.0-beta.22)

[APK 다운로드·설치 차단](#install-help) · [접근성 액세스 거부](#access-help) · [앱 언어 바꾸기](#app-language)

## 처음 쓰는 사람을 위한 세 단계

### 1. 내 폰이나 PC에서 연결 사이트 열기

이 사이트를 **Relay**라고 부릅니다. 이미 주소를 받았다면 그 주소를 여세요. 공기계에 이미 6자리 코드가 떠 있으면 **3단계**로 가세요.

직접 사이트를 만들려면 Cloudflare 무료 계정의 이메일을 인증하고 아래 배포 버튼을 누르세요. GitHub를 연결한 뒤 `SETUP_CODE` 칸에 20자 이상의 비밀 코드를 정해 보관하세요. 배포 후 생긴 `workers.dev` 주소에서 그 코드를 한 번 입력하고 12자 이상의 관리자 비밀번호를 정하세요. 관리자 화면에 **공기계 등록** QR이 나타납니다. 이메일 수신과 배포에는 추가 시간이 걸릴 수 있습니다.

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

공개 배포 버튼은 공개 저장소에서 동작합니다. 비공개인 동안에는 저장소 접근 권한이 있는 계정으로 Cloudflare에서 GitHub 저장소를 가져오고 루트 폴더를 `relay-server`로 지정하세요. [Cloudflare 배포 버튼 안내](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

### 2. Android 공기계 준비하기

1. 공기계 브라우저에서 릴리스를 열어 **Assets**를 펼치고 APK 하나를 받으세요. 다운로드한 파일을 눌러 **설치** 또는 **업데이트**한 뒤 **열기**를 누르세요. 경고창이 뜨면 [다운로드·설치 도움말](#install-help)에서 같은 문구를 찾으세요.
2. Pocket Worker에서 **접근성 권한 → 접근성 설정 열기**를 누르세요. **Pocket Worker 기기 제어**를 선택해 켜고 확인하세요. 스위치가 회색이면 [접근성 액세스 거부 해결 순서](#access-help)를 따르세요.
3. 앱으로 돌아와 **컨트롤러 QR 스캔**을 누르고 **웹 관리자 화면의 공기계 등록 QR**을 읽으세요. 이미 등록했다면 기존 연결을 사용하세요. **온라인**이 뜨면 웹이나 피클에서 바로 조작할 수 있습니다. 직접 멈췄을 때만 **원격 조작 재개**를 누릅니다.

### 3. 웹에서 직접 누르거나 피클에 말하기

| 하고 싶은 일 | 연결 순서 |
| --- | --- |
| 내가 웹에서 조작하기 | 공기계의 **웹 컨트롤러 연결**에서 페어링 코드를 띄우세요. 다른 폰이나 PC의 브라우저에서 Relay를 열고 **기기 코드로 로그인**을 누르세요. 6자리를 입력한 뒤 두 화면의 문구가 같으면 공기계에서 **웹 연결 확인**을 누르세요. 온라인 기기가 한 대면 바로 직접 제어 화면이 열립니다. |
| 피클이 조작하게 하기 | **웹 관리자 화면**에서 공기계를 고르고 **피클 연결 링크 복사**를 누르세요. 비공개 링크를 피클에 한 번 보낸 뒤 원하는 작업을 피클 채팅에 말하세요. |
| iPhone 홈 화면에 추가하기 | Safari에서 사이트를 열고 **공유 → 홈 화면에 추가**를 누르세요. |

**웹에 뜬 QR은 공기계 카메라로** 읽습니다. **공기계에 뜬 QR이나 6자리 코드는 브라우저 로그인용**입니다. 페어링 코드는 5분간 유효합니다. 만료되면 공기계에서 **새 페어링 코드 받기**를 누르세요. 브라우저의 연결 기기를 바꾸려면 Relay 주소 뒤에 `/?pair=1`을, 관리자 화면을 다시 열려면 `/?manage=1`을 붙이세요.

<a id="install-help"></a>

## APK가 다운로드되지 않거나 설치가 차단될 때

먼저 메시지 위쪽에 **GitHub**, **Android 설치 화면**, **Google Play 프로텍트**, **삼성 보안 위험 자동 차단** 중 어느 이름이 보이는지 확인하세요. 각각 해결하는 곳이 다릅니다.

| 공기계에서 보이는 화면 | 이렇게 하세요 |
| --- | --- |
| GitHub 로그인 화면, **404**, 또는 여러 파일 목록 | 저장소에 접근할 수 있는 GitHub 계정으로 로그인한 브라우저에서 릴리스를 여세요. **Assets**를 펼쳐 기본판이나 영어판 APK를 누르세요. 이미 다운로드를 마쳤다면 **파일 / 내 파일 → 다운로드**에서 APK를 누르세요. |
| 설치 화면을 열기 전에 Chrome에서 **위험한 다운로드** 또는 **의심스러운 다운로드**가 뜸 | Chrome의 **⋮ → 다운로드**에서 차단 사유를 확인하세요. 이 저장소의 릴리스에 있는 HTTPS 링크를 사용하고, 파일 검사가 제공되면 결과를 기다리세요. 공식 파일이 위험하다고 표시되면 관리자에게 파일명과 경고 문구를 알려주세요. [Chrome 다운로드 경고 안내](https://support.google.com/chrome/answer/6261569?hl=ko) |
| **이 출처의 앱을 설치할 수 없음**, **출처를 알 수 없는 앱 설치** | 안내창의 **설정**을 누르세요. **실제로 APK를 연 앱**(Chrome, 삼성 인터넷, 내 파일 등)에 대해 **이 출처 허용**을 켜세요. 뒤로 돌아가 **설치** 또는 **업데이트**를 누르세요. 설치가 끝나면 설정에서 **출처를 알 수 없는 앱 설치**를 검색해 방금 허용한 앱의 스위치를 다시 끌 수 있습니다. [Android 설치 도움말](https://support.google.com/pixelphone/answer/7391672?hl=ko) |
| **Google Play 프로텍트**가 앱 검사를 제안함 | **검사**를 누르고 결과를 기다리세요. 검사 후 설치 버튼이 나오면 거기서 진행하세요. Play 스토어의 프로필 사진 → **Play 프로텍트**에서 검사 상태를 볼 수 있습니다. [Google Play 프로텍트 안내](https://support.google.com/googleplay/answer/2812853?hl=ko) |
| **Google Play 프로텍트**가 유해 앱으로 판단하거나 **기기를 보호하기 위해 앱이 차단됨**을 표시함 | Play 프로텍트를 켜 둔 상태에서 경고 문구, APK 파일명, 기기 모델, Android 버전을 프로젝트 관리자에게 전달하세요. 일부 지역에서는 인터넷으로 배포된 앱이 접근성 권한을 요청하면 설치 단계에서 차단될 수 있습니다. 관리자가 해당 빌드를 확인하고 오탐 심사를 요청할 수 있습니다. 검토된 배포본이나 조직에서 승인한 배포 경로를 이용하세요. [Google의 차단 사유와 심사 안내](https://developers.google.com/android/play-protect/warning-dev-guidance?hl=ko) |
| 갤럭시에서 **보안 위험 자동 차단**이 설치를 막았다고 표시함 | 개인 소유 갤럭시에서 **설정 → 보안 및 개인정보 보호 → 보안 위험 자동 차단**을 여세요. 출처를 확인한 이 GitHub APK를 설치하기로 했다면 삼성 안내에 따라 해당 기능을 잠시 끄고, 다운로드한 APK를 다시 열어 설치한 뒤 바로 켜세요. 관리 기기는 관리자에게 문의하세요. [삼성전자서비스 안내](https://www.samsungsvc.co.kr/solution/1711930) |
| 업데이트 중 기존 패키지 또는 서명이 충돌한다고 나옴 | 기존 앱과 같은 서명으로 배포된 파일인지 확인하세요. 직접 빌드한 디버그 APK를 쓰던 경우에는 페어링 보존 방법을 확인할 때까지 기존 앱을 유지하세요. 이번 릴리스의 기본판과 영어판은 같은 인증서로 서명했습니다. |

<a id="access-help"></a>

## 접근성 스위치가 회색이거나 ‘앱의 액세스가 거부됨’이 뜰 때

이 단계는 **APK 설치를 마친 뒤 공기계에서** 진행합니다. 접근성을 켜면 페어링된 조작자가 공기계의 현재 앱 화면을 읽고, 누르고, 글을 입력할 수 있습니다.

1. Pocket Worker에서 **접근성 권한 → 접근성 설정 열기**를 누르세요. 갤럭시는 **설치된 앱**, 기종에 따라 **다운로드한 앱**에서 **Pocket Worker 기기 제어**를 선택하세요. 스위치가 눌리면 켜고 Android 확인창에서 허용한 뒤 4번으로 가세요.
2. Android 13 이상에서 회색 항목을 눌러 **앱의 액세스가 거부됨**이 나오면 **닫기**를 누르세요. Pocket Worker로 돌아와 **접근성 권한 → 스위치가 안 눌리나요? (Android 13+) → Pocket Worker 앱 정보 열기**를 누르세요. 홈 화면에서 Pocket Worker 아이콘을 길게 눌러 **ⓘ 앱 정보**를 열어도 됩니다.
3. **Pocket Worker 앱 정보** 오른쪽 위 **⋮ → 제한된 설정 허용**을 선택하세요. 본인 확인이 뜨면 공기계에서 완료하세요. 다시 **접근성 → 설치된 앱 → Pocket Worker 기기 제어**로 가서 **서비스 스위치를 켜고 허용**하세요. ‘제한된 설정 허용’을 누른 뒤에도 이 마지막 단계가 필요합니다.
4. 앱에 돌아와 설정 목록에 **접근성 서비스 켜짐**이 표시되는지 확인하세요. 등록이 끝나고 Relay에 연결되면 **온라인**으로 바뀝니다. 나중에 접근을 해제하려면 같은 Android 접근성 화면에서 서비스를 끄세요.

**제한된 설정 허용** 메뉴가 보이지 않으면 APK를 설치한 프로필에서 **Pocket Worker 자체의 앱 정보**를 열었는지 확인하고, 접근성 스위치를 다시 확인하세요. 기종에 따라 메뉴 이름이 조금씩 다릅니다. 업무용·보호자 관리 프로필에 ‘관리자가 차단함’이 표시되면 관리자에게 승인을 요청하거나 본인 소유 공기계를 사용하세요. [Android 제한된 설정 안내](https://support.google.com/android/answer/12623953?hl=ko)

<a id="app-language"></a>

## 앱을 영어 또는 한국어로 바꾸기

베타 21을 사용 중이라면 **설정 → 언어 → English**에서 바로 바꿀 수 있습니다. 베타 22부터는 한국어 첫 화면 위쪽의 **English**를 누르면 바로 영어로, 영어 화면의 **한국어**를 누르면 한국어로 바뀝니다. **설정 → 언어**에서 **시스템 / English / 한국어**를 선택할 수도 있습니다. **시스템**은 공기계 언어를 따르고, 지원하지 않는 언어에서는 영어로 표시합니다. Android 13 이상에서는 기기의 앱별 언어 설정에서도 바꿀 수 있습니다. Android 권한 확인창은 기기 언어를 따르며, 웹 컨트롤러 언어는 웹 상단 버튼에서 따로 바꿉니다. [Android 앱 언어 안내](https://developer.android.com/guide/topics/resources/app-languages?hl=ko)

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
| 접근성 스위치가 회색이거나 ‘앱의 액세스가 거부됨’이 뜸 | 앱 정보에서 허용한 뒤 접근성 서비스 스위치를 다시 켜는 순서까지 확인하세요. [접근성 설정 안내](#access-help) |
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

`android-agent`에서 `./gradlew :app:assembleRelease`를 실행하면 시스템 언어를 따르는 기본판을 빌드합니다. 처음부터 영어로 열리는 판은 `-PpocketWorkerInitialLanguage=en`을 추가하세요. 둘은 같은 앱 ID를 사용하며, 덮어 업데이트하려면 같은 배포 키로 서명해야 합니다.

자체 배포 APK의 기본 주소는 `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`로 지정할 수 있습니다. 실제 기기의 절전 정책과 서드파티 앱 편집기 동작은 테스트 환경과 다를 수 있습니다.

</details>

## 라이선스와 이용 책임

AGPL-3.0-only입니다. 본인이 제어하는 기기와 계정에서 개인 연구·자동화 목적으로 사용하세요. 브라우저 세션을 포함해 이용하는 앱과 모델 제공자의 약관을 준수하고 승인한 작업 결과를 확인하세요. [라이선스](LICENSE) · [서드파티 고지](NOTICE) · [후원](.github/FUNDING.yml)
