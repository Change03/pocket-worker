[English](README.md) | [한국어](README.ko.md)

# Pocket Worker

**iPhone·Android·PC에서 명령하고, Android 공기계에서 실행합니다.**

“지금 화면에서 초안을 써 줘” 또는 “네이버에서 찾아보고 블로그 앱에 초안을 작성해 줘”처럼 원하는 결과를 말하세요. 베타 12에서 피클을 연결하면 그 공기계의 기본 조작자가 됩니다. 피클이 첫 단계부터 앱을 열고, 글을 입력하고, 요청한 글을 발행할 수 있습니다.

| 역할 | 지원 플랫폼 | 사용 방법 |
| --- | --- | --- |
| 컨트롤러 | iPhone·iPad | Safari 또는 홈 화면에 추가한 PWA |
| 컨트롤러 | Android | 모바일 웹·PWA 또는 APK의 원래 폰 모드 |
| 컨트롤러 | PC | 데스크톱 브라우저 |
| 컨트롤러 | ChatGPT 앱·웹 | Relay와 연결한 Custom GPT Actions |
| Worker | **Android 10 이상 공기계 필요** | 접근성 서비스를 사용자가 켠 APK |
| 선택적 비전 | Android 11 이상 | 소유자가 허용한 화면 캡처 |

## 빠른 시작 · 세 단계

[![Deploy to Cloudflare Workers](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Change03/pocket-worker/tree/main/relay-server)

<!-- Change03/pocket-worker를 공개하면 Cloudflare가 독립적인 relay-server 폴더를 복사해 배포합니다. -->
외부 사용자는 이 저장소가 공개되면 버튼을 사용할 수 있습니다. 비공개인 동안 소유자는 Cloudflare 대시보드에서 GitHub 저장소를 가져와 루트 폴더를 `relay-server`로 지정하고 `SETUP_CODE`를 Secret으로 등록할 수 있습니다. 직접 조작하는 시간은 약 3분을 목표로 하며 이메일 도착, 첫 배포, APK 다운로드 시간은 별도입니다. [Cloudflare 배포 버튼 안내](https://developers.cloudflare.com/workers/platform/deploy-buttons/)

1. **무료 서버 띄우기 · 약 2분.** 카드 등록 없이 Cloudflare Workers 무료 계정에 가입하고 이메일을 인증하세요. 위 버튼을 눌러 GitHub를 연결한 뒤, 배포 화면의 `SETUP_CODE` 칸에 비밀번호 관리자로 만든 20자 이상의 비밀 코드를 넣으세요. 배포 후 나온 `workers.dev` 주소를 열어 같은 코드를 한 번 입력하고, 별도의 관리자 비밀번호를 12자 이상으로 정하세요. 웹에 공기계 등록 QR이 표시됩니다. Cloudflare에 저장한 설정 코드는 그대로 보관하세요.
2. **공기계 준비 · 약 1분.** Android 10 이상 공기계에 APK를 설치하세요. **공기계 → 컨트롤러 QR 스캔**을 눌러 내가 배포한 웹의 QR을 읽으면 주소 입력과 기기 등록이 끝납니다. 앱에서 접근성, 배터리 최적화 제외(선택), ChatGPT 또는 API 설정, 원래 폰 연결 네 항목을 확인하고 공기계 세션을 시작하세요. [최신 APK 받기](https://github.com/Change03/pocket-worker/releases)
3. **원래 폰에서 명령하기.** iPhone은 Safari에서 내 Relay 주소를 열고 **공유 → 홈 화면에 추가**를 누르세요. Android와 PC도 웹에서 명령할 수 있습니다. **두 폰 모두 Android라면 APK만으로 연결**할 수 있습니다. 공기계의 **원래 폰 연결**에서 코드를 띄우고, 다른 폰의 **원래 폰** 탭에서 6자리를 입력하거나 QR을 스캔하세요. 문구가 같으면 공기계에서 **이 원래 폰과 연결**을 누르고 “네이버 열어줘”처럼 요청하세요. ChatGPT Custom Action은 선택입니다.

웹에 뜬 등록 QR은 **공기계가**, 공기계에 뜬 QR은 **원래 폰이** 읽습니다. 둘 다 5분간 유효합니다. 카메라를 쓸 수 없으면 두 폰의 **설정**에 같은 Relay 주소를 넣고 **연결 테스트**를 누르세요. 앞뒤 공백, 생략한 `https://`, 끝 슬래시는 앱이 보정합니다. 원래 폰에서 공기계의 6자리를 입력해 수동으로 연결할 수 있습니다.

웹은 브라우저 언어를 따르며 상단 버튼으로 전환한다. Android는 시스템·English·한국어를 지원한다. 명령을 만들 때 선택한 언어가 모델의 타임라인과 승인 설명에 적용된다.

## 공기계 화면 실시간으로 보기

1. 페어링한 공기계에서 **실시간 화면 → 화면 공유 시작**을 누른다. Android 안내에서 공유할 앱이나 전체 화면을 선택한다. 네이버에서 다른 앱으로 이동하는 모습까지 보려면 **전체 화면**을 선택한다.
2. 원래 폰의 Android 앱 또는 iPhone·PC 웹 컨트롤러에서 같은 기기를 선택하고 **실시간으로 보기**를 누른다. 영상을 보면서 기존 입력란으로 명령을 보낼 수 있다.
3. 원래 폰의 **시청 종료**, 공기계의 **화면 공유 중지**, 또는 Android 공유 알림으로 중지한다. 다시 공유할 때는 공기계에서 허용해야 한다. 공기계를 잠그거나 시청 화면을 닫으면 공유가 끝난다. Android가 보호하는 화면은 영상에서도 가려진다. [Android 화면 공유 안내](https://developer.android.com/media/grow/media-projection?hl=ko)

영상은 소리 없이 WebRTC로 전송한다. 운영 Relay는 연결 정보를 교환하고, 두 기기는 영상을 직접 주고받는다. 영상 프레임은 Workers 요청과 SQLite 저장 공간을 쓰지 않는다. 일부 통신사·회사망에서는 직접 연결이 막힐 수 있다. 이때는 두 기기를 같은 Wi-Fi에 연결한다. 서버 운영자가 Cloudflare Realtime TURN을 사용하려면 Worker의 시크릿에 `TURN_KEY_ID`와 `TURN_KEY_API_TOKEN`을 설정한다. 두 기기가 접속하면 만료되는 임시 인증 정보가 발급된다. TURN 사용량에는 Realtime의 별도 요금제가 적용된다. [TURN 설정](https://developers.cloudflare.com/realtime/turn/generate-credentials/) · [TURN 요금](https://developers.cloudflare.com/realtime/turn/faq/)

실시간 영상에는 페어링된 개인 컨트롤러 한 대만 접속할 수 있다. 외부 AI용 Delegate 토큰과 ChatGPT Custom Action에는 시청 권한이 없다.

## Using with External Cloud Agents (Pickle, Muse, Operator/dot)

공기계에 베타 12 이상 APK를 덮어 설치하고 세션을 시작한다. 원래 폰 웹 컨트롤러에서 페어링된 공기계를 선택하면 **피클로 공기계 제어**가 보인다.

1. **피클 연결 링크 복사**를 누른다. 기본 **공기계 제어** 연결에 앱 전환·입력·발행 권한이 포함된다. 베타 11에서 공유했던 공기계 링크도 여기서 한 번 다시 복사하면 같은 주소에 적용된다.
2. 이 비공개 링크를 피클 채팅에 한 번 보내고 원하는 작업을 말한다. 피클이 링크를 열면 해당 공기계에 자동으로 연결된다. 다음 작업에도 같은 링크를 쓴다. 원래 폰에서 새로고침하거나 다시 로그인한 뒤에도 **연결 관리 → 링크 복사**에서 같은 링크를 가져올 수 있다.
3. 피클에 “블로그 열어서 ‘pocket worker 성공’이라고 올려 줘”처럼 한 번 말한다. 원래 폰에서 보내도 연결된 기기의 기본값은 **피클 · 직접 조작**이다. 피클이 연결 페이지를 열거나 새로고침하면 `TASK_GOAL`에 이미 보낸 목표가 보인다. 다음 동작을 고르려면 피클의 브라우저가 열려 있어야 한다. **공기계 AI**를 선택하면 공기계의 모델이 실행한다. 결제·삭제·계정 인증·기기 권한은 소유자가 확인한다.
4. 링크에는 만료일이 없다. **연결 관리 → 연결 끊기**를 누르면 해당 링크가 즉시 무효가 되고 실행 중인 작업에 취소를 보낸다. 공기계의 페어링을 해제해도 연결이 끊긴다. 기존 기간제 키트에는 원래 만료 시각과 승인 담당자가 적용된다. 무기한으로 전환하려면 새 링크를 한 번 공유한다. **연결 옵션**에서 1시간·24시간 키트와 **명령 보내기** 모드도 고를 수 있다. **앱 하나만 제어**에서는 앱별 승인 담당자를 정할 수 있다. 기존 앱 전용 링크는 원래 범위를 유지한다.

| 동작 | 개인 컨트롤러 | Delegate |
| --- | --- | --- |
| 상태·타임라인 | 페어링한 기기와 작업 | 발급 범위의 기기와 해당 토큰의 작업 |
| 작업 제출·취소 | 내 기기 | 동시 1건, 직접 제출한 작업만 취소 |
| 앱 화면 읽기·단일 조작 | 공기계 한 대 또는 앱 하나 공유 | 직접 조작 키로 시작한 본인 작업만 가능 |
| 민감 작업 승인·질문 응답 | 가능 | 공기계 조작자는 일반 앱 동작을 직접 수행하고 허용된 질문에 답한다. 보호된 요청은 소유자가 확인한다. 앱 하나의 승인 담당자는 자기 작업에 응답할 수 있다. |
| 기기 페어링·삭제 | 가능 | 403 |
| 토큰 조회·발급·즉시 폐기 | 관리자 웹 세션 | 403 |

외부용 API는 `GET /status`, `POST /jobs`(deviceId·requestId·goal·선택적인 language), `GET /jobs/{id}`, `POST /jobs/{id}/cancel`이다. 재시도할 때는 같은 requestId를 사용한다. 직접 조작 키는 현재 화면 ID와 함께 `POST /jobs/{id}/actions`를 사용한다. 공유 범위는 버튼·입력칸 이름 최대 32개와 짧은 화면 문구 최대 8개다. 입력칸 값과 스크린샷은 목록에서 제외한다. 전달한 화면은 동작 선택·취소 시 또는 최대 180초 후 지운다. 앱 하나의 직접 조작 키를 발급할 때 `reviewer`를 `delegate`로 지정하면 피클은 현재 `approvalId`, `observationId`, `actionDigest`로 `POST /jobs/{id}/approve`를 호출한다. 질문에는 `questionId`와 `answer`로 `POST /jobs/{id}/answer`를 호출한다. Relay는 응답 주체를 기록한다. 이 옵션을 생략하면 소유자가 승인한다. 관리자 웹은 `POST /delegates/link`에 `deviceIds`(공기계 한 대)와 `controlScope:"phone"`, `operator:true`를 보낸다. 공기계 제어에서 `OPEN_APP`과 `HOME`을 쓸 수 있다. 앱 선택 화면에 최대 24개 이름이 표시되며 목록 밖 앱도 정확한 설치 이름으로 열 수 있다. 시스템 설정·인증 도구·보호 화면은 공기계에서 직접 다룬다. 단일 앱 공유에는 `directApp`과 `reviewer`를 보낸다. 소유자·기기·앱·승인 담당자가 같으면 같은 링크가 반환된다. `linkId`도 함께 보내면 해당 연결이 유효할 때만 다시 복사한다. `GET /delegates`로 연결을 조회하고 `DELETE /delegates/{id}`로 해제한다. Durable Object는 토큰마다 최근 60초간 요청 12회, 하루 허용 요청 600회·새 작업 10건·GPT 호출 시도 40회로 제한하고 UTC 자정에 일일 사용량을 갱신한다. 한도 초과는 429로 반환한다. Cloudflare에는 이미 도착한 HTTP 요청도 집계된다. Delegate 페이지는 자동 폴링을 하지 않는다.

## 일일 대시보드

웹·Android 모두 `GET /status`로 소유자 Object의 요청, SQLite 쓰기, ChatGPT·OpenAI 호출 시도와 다음 UTC 자정을 조회한다. 기기 전용 토큰은 자신의 기기와 작업만 조회한다. 무료 한도 사용률은 이 소유자의 관측치로 계산한다. 60초 이상 업무 메시지가 없는 열린 소켓은 **절전 대기 · 유휴 추정**으로 표시한다. 실행·승인 대기 상태에서 화면이 보이고 푸시가 2.5초간 없을 때만 작업을 보완 조회한다. 백그라운드에서는 조회를 멈추고 복귀하면 한 번 갱신한다.

작업 중에는 공기계 알림창을 내려 현재 단계를 보거나 **중지**를 누를 수 있다. Pocket Worker의 세션 화면에서도 중지할 수 있다. 선택적 비전은 Android 14 이상에서 대상 앱 창을 캡처한다. Android 11–13에서는 화면을 대상 앱 영역으로 자르고 다른 창이 겹친 프레임은 건너뛴다. 앱이 전면에서 유휴 상태로 60초간 있으면 저밝기 대기 화면에 배터리 잔량·온도와 충전 보호 안내가 표시된다. [화면 구성과 응답 예시](docs/controller-design.ko.md) · [운영 가이드](relay-server/protocol.md)

## 두 폰 연결하기

- iPhone·Android·PC에서는 웹 컨트롤러를 열 수 있다. Android에서 APK를 쓰려면 **원래 폰 → 공기계 코드로 연결**을 누른다. 개인 Relay 키로 기존 기기 목록에 로그인하는 옵션도 제공한다. 6자리 코드는 **공기계 페어링 코드** 칸에 입력한다.
- 같은 공기계에 두 번째 컨트롤러나 Custom GPT를 연결하려면 공기계의 **원래 폰 → 새 페어링 코드 받기**를 누른다. 새 6자리와 QR이 함께 바뀌며 남은 시간은 중계 서버 기준이다. 원래 폰에 새 코드를 입력하고 두 폰의 확인 문구를 대조한다. 연결된 공기계 세션은 계속 사용할 수 있다. 코드로 연결한 기기는 그 공기계 한 대의 권한을 공유한다. 기존 운영자 키로 여러 기기를 관리하던 사용자는 같은 로그인 방식을 계속 쓸 수 있다.
- **접근성 권한 → 접근성 설정 열기**에서 **Pocket Worker 기기 제어**를 켠다. 직접 설치한 APK에서 접근이 거부될 경우, 신뢰할 수 있는 APK라면 **Pocket Worker 앱 정보 열기 → ⋮ → 제한된 설정 허용**이 표시되는지 확인한 뒤 접근성 설정으로 돌아간다. 제조사와 관리 정책에 따라 메뉴가 다르다. [Android 안내](https://support.google.com/android/answer/12623953?hl=ko)
- **배터리 최적화 설정 → Pocket Worker 배터리 제한 해제**는 해당 앱의 시스템 동의 창을 연다. 선택 사항이며 이미 허용했으면 완료 상태가 표시된다. [Android 배터리 최적화](https://developer.android.com/training/monitoring-device-state/doze-standby)
- **ChatGPT → ChatGPT로 로그인**을 누르면 브라우저가 열린다. 동의 후 열린 `127.0.0.1`에서 **Pocket Worker로 돌아가기**를 누른다. 공기계 앱에 **ChatGPT 플랜 연결됨**이 뜨면 설치를 계속한다. 이미 연결했다면 모델 카드의 **연결 확인**으로 사용 가능한 모델을 조회할 수 있다. **OpenAI API / Gemini**는 해당 계정의 키와 모델 ID를 저장한다. [공식 로그인 절차](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
- **“네이버 열어줘”**처럼 설치된 앱 하나를 여는 명령은 공기계가 직접 처리한다. 원래 폰의 입력란 아래에 접수 상태가 표시되고, 해당 앱이 화면에 나타나면 완료를 알린다. 이 과정의 모델 호출은 0회다. 검색이나 글쓰기까지 요청하면 기존 AI 실행 흐름을 사용한다.
- 개인 컨트롤러에서는 현재 앱에서 시작할 수 있다. 앱을 지정하면 설치된 이름을 기기 안에서 찾고, 목표에 맞춰 다른 앱으로 이동할 수 있다. 같은 세션에서 최근 앱을 가리켜 “거기서 검색해 줘”라고 이어갈 수 있다. 시스템 설정과 인증 화면은 사용자가 직접 조작한다. 공기계 AI 모드에서는 발행 전 소유자에게 승인을 요청한다. 피클 조작 모드에서는 요청한 글을 직접 발행한다.
- 배너나 타이머가 갱신되는 화면에서는 누르려던 버튼이나 입력칸을 다시 찾아 진행한다. 대상을 두 번 연속 확인하지 못하면 원래 폰에서 안내를 받고, 공기계 화면을 확인한 뒤 답장해 이어갈 수 있다. 민감 작업은 승인받은 화면이 바뀌면 취소한다.

계정 로그인이 필요한 대상 앱은 공기계에서 직접 로그인한다. 비밀번호·인증번호·CAPTCHA 화면은 소유자가 처리한다. 최초 확인은 검색처럼 외부 효과가 없는 작업으로 시작한다.

## 원래 폰의 ChatGPT에서 연결하기

Relay가 배포되어 있고 공기계 페어링을 마친 후의 절차다. GPT 만들기는 웹 편집기에서 진행하며, 생성·사용 자격은 계정과 워크스페이스 설정에 따른다. [GPT 만들기](https://help.openai.com/en/articles/8554397-creating-and-editing-gpts)

1. 웹 GPT 편집기의 **Actions → Import from URL**에 위 **GPT Actions 가져오기용 OpenAPI** 링크를 넣는다. 내용 붙여넣기에는 [openapi.yaml](relay-server/openapi.yaml)을 사용한다.
2. 인증을 **OAuth**로 선택한다. 자체 배포라면 Cloudflare의 **Settings → Variables and Secrets**에서 `GPT_CLIENT_ID`와 `GPT_CLIENT_SECRET`를 등록한 뒤 편집기에 같은 값을 넣는다. 운영 Relay의 인증 URL은 `https://내-Relay-주소/oauth/authorize`, 토큰 URL은 같은 도메인의 `/oauth/token`이다. scope는 `devices.read commands.read commands.write approvals.write`이다.
3. 편집기에 표시된 **정확한 콜백 URL**을 복사한다. Relay의 GPT 설정 화면에 개인 Relay 연결 키와 콜백을 입력해 등록한다. 내 Relay 주소 뒤에 `/setup/gpt`를 붙여 여세요.
4. GPT 지침에는 “사용자가 요청한 기기에서만 명령을 실행한다. 작업 ID를 보관하고 상태를 조회한다. 승인 요청에는 앱·대상·금액 또는 수신인을 보여 주고 해당 동작에 대한 사용자의 명시적 결정을 받는다”를 넣는다.
5. 원래 폰의 ChatGPT에서 “내 공기계 목록 보여줘”라고 요청한다. 최초 인증에서 공기계의 새 코드와 확인 문구를 사용하거나 기존 Relay 계정으로 로그인한다. 검색을 맡기고 “방금 작업 결과 보여줘”로 조회한다.

Actions는 장시간 열린 요청을 유지하기 어려워 서버가 `202`와 작업 ID를 먼저 반환한다. 열린 대화에서는 `getCommand`로 상태를 읽고, 닫힌 대화의 알림은 원래 폰 APK가 받는다. 민감 동작의 승인·거절 Action에는 `x-openai-isConsequential`을 설정했다. [Actions 인증](https://developers.openai.com/api/docs/actions/authentication) · [시간 제한과 확인 동작](https://developers.openai.com/api/docs/actions/production)

## 실행 구조

```mermaid
flowchart LR
    P["iPhone · Android · PC 브라우저/PWA"] <-->|"HTTPS / 상태 WSS"| R
    G["원래 폰 · ChatGPT Actions"] -->|"사용자별 OAuth / HTTPS"| R
    C["원래 폰 · Controller APK"] <-->|"HTTPS / 상태 알림 WSS"| R
    R["Cloudflare Worker"] --> O["소유자별 SQLite Durable Object"]
    R --> P["OAuth 및 페어링 Registry"]
    W["공기계 · Worker APK"] <-->|"기기 Bearer / WSS"| O
    W -->|"선택한 앱의 관찰값"| L["ChatGPT 플랜 / OpenAI API / Gemini"]
    L -->|"단일 JSON 액션"| W
    W <-->|"UI 트리·제스처·선택적 캡처"| A["네이버 · 쿠팡 · 카카오톡"]
```

공기계가 외부로 WebSocket을 연다. 공유기 포트 포워딩과 상시 PC가 필요하지 않다. 한 소유자의 여러 공기계는 같은 Object에서 기기 ID로 구분한다. 명령 조회와 소유권 확인을 한 번에 처리하고, 다른 소유자의 요청은 다른 SQLite 데이터베이스로 라우팅한다. [중계 프로토콜과 무료 한도](relay-server/protocol.md)

공기계는 관찰 → 모델 제안 → 로컬 검증 → 실행 → 보고 순서로 최대 20스텝을 수행한다. 매 단계마다 작업 언어에 맞는 `display_status`, 시각, 경과 시간을 기록한다. 민감한 클릭·입력·화면 이동은 실행 전에 멈춘다. 승인은 특정 작업·단계·화면·동작에 묶이고 최대 180초 또는 남은 작업 기한까지 유효하다. 공기계가 클릭 직전에 실제 노드와 원문 버튼명을 다시 읽는다. 화면·금액·버튼명이 바뀌면 작업을 취소한다. 편집기 버튼 안에 글자가 따로 있어도 그 원문으로 **임시저장**과 **등록**을 구분한다. 피클 공기계 연결에서는 일반 편집기의 **등록**을 피클이 직접 수행한다. 터치 직후 결과가 불확실하면 `OUTCOME_UNKNOWN`으로 중단한다.

### GPT 로그인과 API 키

공기계의 `ChatGptPlanProvider`는 공식 OSS 로그인 흐름, PKCE, 127.0.0.1 콜백, 검증된 ID 토큰과 플랜 사용 동의를 사용한다. 발급받은 모델 실행 토큰으로 공기계가 직접 Responses API를 호출한다. 사용 가능한 모델은 해당 계정의 카탈로그에서 가져온다. 플랜 사용 대상에는 자격을 갖춘 Plus·Pro 계정과 지원되는 앱이 포함된다. OpenAI는 오픈소스 파트너와 선정된 비공개 클라이언트에 플랜 연동을 제공한다. 이 비공개 배포본의 개별 승인 여부는 확인되지 않았다. 원래 폰에 기기 제어권을 주는 **Relay OAuth**는 별도 권한이다. [플랜 연동 자격](https://developers.openai.com/siwc/quickstart) · [OSS 로그인](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) · [모델 호출](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)

이 구현은 ChatGPT WebView 쿠키나 DOM을 수집하지 않는다. OpenAI 이용약관에는 출력의 자동 추출 제한이 있으며, 모바일 인증 가이드는 시스템 브라우저를 지정한다. 독립 Controller에 **ChatGPT로 계속**을 제공하려면 운영자가 해당 Identity 클라이언트의 등록과 리디렉션 설정을 마쳐야 한다. 개인 키 모드와 공식 플랜 모드의 비용·한도는 각 제공자 계정에 적용된다. [모바일 로그인](https://developers.openai.com/siwc/native-mobile) · [OpenAI 이용약관](https://openai.com/policies/terms-of-use/) · [플랜 연동 약관](https://openai.com/policies/sign-in-with-chatgpt-terms/)

### 공기계 운영

- Android 10(API 29) 이상에서 UI 트리를 쓴다. Android 11(API 30)부터 선택적 비전을 지원하고, API 34부터 창 단위 캡처를 사용한다. 노출되지 않는 뷰·라벨이 없는 버튼·보안 화면에서는 직접 조작이 필요할 수 있다. [Android 접근성 서비스](https://developer.android.com/guide/topics/ui/accessibility/service)
- 공기계의 **배터리 최적화 설정**에서 디스플레이와 배터리 최적화 설정을 열 수 있다. 충전 중 화면 켜짐이 필요하면 기기 개발자 옵션의 해당 항목을 선택한다. 보안 잠금이 걸리면 현장에서 잠금을 해제한다. 부분 웨이크록은 작업 중 최대 15분으로 제한한다. 장시간 연결 지속 여부는 제조사 절전 정책과 네트워크에 영향을 받는다. [포그라운드 서비스](https://developer.android.com/develop/background-work/services/fgs/service-types) · [Keyguard](https://developer.android.com/reference/android/app/KeyguardManager)
- API 키·토큰은 공기계의 Android Keystore 키로 암호화한다. 비전 이미지는 선택한 모델에만 보내며 Relay SQLite에는 저장하지 않는다. 승인 화면과 작업 결과는 원래 폰에서 확인할 수 있도록 Relay에 제한된 기간 저장한다.
- 이 저장소의 배포 방식은 직접 설치 APK다. Google Play는 일반 앱이 접근성 API로 자율적으로 행동을 계획·실행하는 용도를 제한한다. 이 앱은 `isAccessibilityTool=false`로 선언한다. [Google Play 정책](https://support.google.com/googleplay/android-developer/answer/10964491)

## 개발·검증

| 위치 | 내용 |
| --- | --- |
| [android-agent](android-agent/) | Kotlin DSL, Compose, Coroutines, OkHttp, Gradle Wrapper |
| [core/accessibility](android-agent/app/src/main/java/dev/pocketworker/agent/core/accessibility/) | 화면 트리, 노드 클릭·텍스트·제스처·비전 |
| [core/llm](android-agent/app/src/main/java/dev/pocketworker/agent/core/llm/) · [core/agent](android-agent/app/src/main/java/dev/pocketworker/agent/core/agent/) | 제공자와 실행·승인 루프 |
| [core/network](android-agent/app/src/main/java/dev/pocketworker/agent/core/network/) · [ui](android-agent/app/src/main/java/dev/pocketworker/agent/ui/) | 인증·페어링·백오프·알림과 두 기기의 화면 |
| [relay-server](relay-server/) | Cloudflare Worker, SQLite Objects, OAuth, OpenAPI, 로컬 통합 테스트 |
| [개발 프롬프트](docs/implementation-prompt.ko.md) | 재사용할 수 있는 요구사항과 단계별 완료 조건 |

Android Studio에서 `android-agent`를 연다. JDK 17 또는 21, Android SDK Platform 36.1, Build Tools 36.0.0이 필요하다. Windows에서 다음을 실행한다.

```powershell
cd android-agent
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

macOS·Linux에서는 `./gradlew`를 사용한다. APK는 `app/build/outputs/apk/debug/app-debug.apk`에 생성된다. 자체 Relay를 기본값으로 넣으려면 `-PpocketWorkerRelayUrl=https://YOUR-WORKER.workers.dev`를 추가한다. 에뮬레이터에서 승인·거절·화면 변경·20스텝 계측 검사는 `:app:connectedDebugAndroidTest`로 실행한다. 승인 테스트는 모의 모델과 화면을 사용한다. 별도 검증용 에뮬레이터에서 실제 네이티브 입력·클릭·스크롤도 검사하려면 디버그 APK와 androidTest APK를 `-PpocketWorkerInstrumentFixture=true`로 빌드·설치하고 접근성 서비스 활성화 후 계측 테스트를 실행한다. 검증용 앱은 릴리스 APK의 기본 목록에서 제외된다.

Relay는 Node 22.12 이상에서 실행한다.

```sh
cd relay-server
npm ci
npm test
npm run dev
```

`npm test`는 임의의 루프백 포트에서 `wrangler dev --local`을 띄우고 임시 SQLite와 임의의 테스트 키를 쓴다. 테스트 전용 상태 조정 경로는 `test/wrangler.jsonc`에서만 빌드된다. 자체 서버의 비밀키·배포·사용량 확인 절차는 [Relay 운영 문서](relay-server/protocol.md)에 있다.

### 베타 검증 범위

로컬 Wrangler에서 인증·페어링·소유자 격리·자동 pong·일일 카운터·UTC 자정·승인 만료와 SQLite 정리를 검사한다. Android 테스트는 재연결 정책, 거절·중복·만료 승인, 변경된 버튼·화면, 20단계 상한을 다룬다. 전용 에뮬레이터에서 실제 입력 필드·버튼·스크롤을 접근성 서비스로 조작했다. 모바일 WebKit·Chromium에서 QR 링크·페어링과 Relay 승인을 검사했다. 실물 iPhone 홈 화면 설치, 사용자 모델 계정 추론, 서드파티 앱 계정 및 24시간 연속 운영은 해당 기기에서 확인해야 한다.

## 라이선스·후원·면책

프로젝트는 GNU Affero General Public License v3.0 only로 제공한다. Gradle Wrapper에는 기존 Apache-2.0이 적용된다. 후원 템플릿에 실제 GitHub Sponsors 계정, Buy Me a Coffee 계정 또는 직접 후원 링크를 넣으면 활성화할 수 있다. [프로젝트 라이선스](LICENSE) · [제3자 고지](NOTICE) · [후원 템플릿](.github/FUNDING.yml)

자신이 관리하는 기기·계정을 대상으로 하는 개인 연구 및 자동화 프로젝트다. 대상 앱과 모델 제공자의 이용약관을 지키고, 외부 효과가 있는 동작을 승인하기 전에 대상과 금액을 확인해야 한다. 실행 결과에 대한 책임은 사용자에게 있다.

## 자주 막히는 곳

- **Cloudflare에서 10034가 떠요.** 배포에 사용한 계정의 인증 메일을 열어 인증하세요. 메일이 없으면 프로필에서 재발송하고 배포를 다시 누르세요. 인증한 같은 계정에서 계속 발생하면 Cloudflare 계정 지원으로 문의하세요. [이메일 인증 안내](https://developers.cloudflare.com/fundamentals/setup/account/verify-email-address/)
- **workers.dev 주소가 열리지 않아요.** Cloudflare의 **Workers & Pages → Your subdomain**에서 하위 도메인을 설정하세요. 해당 Worker의 **Settings → Domains & Routes**에서 workers.dev 경로를 활성화한 뒤 전체 주소로 앱의 연결 테스트를 실행하세요. [workers.dev 설정](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/)
- **Android 13 이상에서 접근성 스위치가 회색이에요.** **접근성 권한 → 스위치가 안 눌리나요? → Pocket Worker 앱 정보 열기**를 누르세요. 신뢰하는 APK라면 우측 상단 **⋮ → 제한된 설정 허용**을 선택하고 접근성 화면에서 서비스를 켜세요. 제조사·업무 프로필 정책에 따라 메뉴 표시가 달라집니다. [Android 제한된 설정 안내](https://support.google.com/android/answer/12623953)
- **공기계를 하루 종일 충전해도 되나요?** 기기가 지원하면 배터리 보호 설정에서 **최대 80% 충전**을 선택하세요. 앱의 대기 화면에서 배터리 온도와 잔량을 확인할 수 있습니다. [Pixel 충전 옵션](https://support.google.com/pixelphone/answer/6090612)

브라우저에서 **로그인 응답을 받았습니다 → Pocket Worker로 돌아가기**를 누르세요. 버튼이 열리지 않으면 최근 앱에서 Pocket Worker를 선택하세요. 앱이 앞에 열리면 일회용 인증 코드를 교환하고, 계정과 권한을 검증한 뒤 **ChatGPT 플랜 연결됨**을 표시합니다. 로그인 전에는 **OpenAI 로그인 연결 진단**으로 공기계가 OpenAI와 보안 연결을 맺고 공개 키를 읽을 수 있는지 확인할 수 있습니다. `HTTP 400 / invalid_grant`가 뜨면 앱에서 새 로그인을 시작하세요. `DNS`, `TLS`, `TIMEOUT`이 뜨면 코드 위에 표시되는 안내를 따르세요. 문제가 반복되면 진단 코드 한 줄만 공유하세요. [OpenAI 로그인 절차](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
