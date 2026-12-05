# 안드로이드 공기계 에이전트 개발 프롬프트

이 문서는 초기 제안입니다. 현재 APK는 공기계에 설치하고, 조작은 브라우저나 피클에서 합니다. [최신 설치 및 사용 안내](../README.ko.md)

시니어 안드로이드 시스템 엔지니어이자 에이전트 개발자로서, 사용자가 소유한 두 안드로이드 폰을 잇는 오픈소스 프로젝트를 구현하라. 원래 폰은 명령과 승인을 담당하고 공기계는 지정한 네이티브 앱을 조작한다. 예를 들어 사용자가 “네이버에서 내일 서울 날씨를 찾아줘”라고 하면 공기계에서 네이버 앱을 열고, 화면에서 읽은 예보를 원래 폰에 보낸다. 실제 화면에 없는 정보를 결과로 채우지 않는다.

## 제품 구조

- 단일 APK에 Worker와 Controller 모드를 둔다. 원래 폰의 진입점은 ChatGPT 앱·웹의 Custom GPT Actions와 APK의 Controller 모드 두 가지다. 경량 웹 Controller도 같은 HTTP 계약을 사용한다. Worker 모드만 접근성 권한을 요청한다.
- Cloudflare Workers와 소유자별 SQLite Durable Object로 Relay를 만든다. Worker는 기기 전용 Bearer로 인증한 WSS 연결을 연다. Controller는 소유자별 Relay 세션으로 명령을 생성하고 결과를 읽는다. 페어링, 모델 실행, 사용자 승인을 독립된 권한으로 다룬다.
- 사용자는 공기계에 표시된 6자리 코드나 QR을 원래 폰에 입력해 페어링한다. 코드는 짧게 만료시키고 시도 횟수를 제한한다. 양쪽에서 기기를 식별하고 공기계에서 연결을 확인하면 기기 전용 자격 증명을 발급한다. 사용자가 연결을 해제할 수 있어야 한다.

## GPT 로그인과 모델 제공자

1. 기본 `ChatGptPlanProvider`를 `LLMProvider`의 구현으로 둔다. 공기계에서 시스템 브라우저(Custom Tabs)로 공식 오픈소스 Sign in with ChatGPT를 열고 사용자에게 플랜 사용 동의를 받는다. 설치별 host ID, OAuth Authorization Code + PKCE(S256), state, nonce와 문서에 지정된 127.0.0.1 콜백을 사용한다. 이 로컬 콜백은 공기계에서 열린 브라우저로 완료한다. ID 토큰의 서명·issuer·audience·만료·nonce와 발급된 scope를 검증한다. [공식 등록·로그인 계약](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
2. 지원되는 계정과 승인 범위에서 공기계가 모델 목록을 조회하고 `/v1/responses`를 직접 호출한다. HTTP 요청에는 `store=false`, `stream=true`를 적용한다. 스트림 완료와 단일 액션 스키마 검증 후에만 실행한다. 부분 응답·중복 이벤트·중단된 응답은 행동으로 변환하지 않는다. 로그인 갱신 실패 또는 인증 도전은 `REAUTH_REQUIRED`로 보고하고 공기계 소유자가 다시 인증하도록 한다. 사용 한도 도달은 별도 오류로 표시하며 유료 API 모드 전환은 사용자가 선택한다. [공식 모델 호출 계약](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)
3. 선택 가능한 `OfficialApiProvider`는 사용자가 입력한 OpenAI 또는 Gemini API 키와 선택한 모델로 같은 관찰값을 처리한다. 각 제공자의 응답을 동일한 단일 액션 타입으로 변환한다. 키와 갱신 토큰은 Android Keystore에서 생성한 키로 암호화해 앱 전용 저장소에 보관하고 Relay·로그·APK 소스에서 제외한다.
4. ChatGPT Actions는 Relay의 OAuth 클라이언트다. 원래 폰은 6자리 코드나 QR로 로그인 절차를 시작한다. 공기계에서 문구를 대조하고 확인한 뒤에만 해당 기기 제어권을 발급한다. 앱 이름은 대화에서 설치 앱과 대조하고 이름이 모호하면 다시 묻는다. 원래 폰의 APK·웹은 등록 가능한 경우 공식 ChatGPT Identity 로그인으로 Relay 세션을 만든다. 이 클라이언트 등록에는 제공자의 자격 조건이 있다. 자체 호스팅에서 사용할 수 없는 경우에는 개인 Relay 연결 키를 제공한다. 사용자·기기 식별에는 Relay가 검증한 소유권을 사용한다. WebView 쿠키, JS 주입, DOM·비공개 응답 스트림 가로채기는 구현 대상에서 제외한다. [연동 선택 가이드](https://developers.openai.com/siwc/quickstart) · [Android 로그인](https://developers.openai.com/siwc/native-mobile)

## 공기계 실행 규칙

- Kotlin, Jetpack Compose, Coroutines, OkHttp, Gradle Kotlin DSL을 사용한다. 패키지는 `core/accessibility`, `core/llm`, `core/agent`, `core/network`, `ui`로 나눈다. Android 10(API 29)에서는 UI 트리 전용, 30 이상에서는 사용자가 허용한 경우 트리와 비전을 결합한다.
- 실행 순서는 Observe → Think → Act → Report다. 관찰마다 `observationId`, 활성 패키지, 창, 화면 크기·회전, 노드 식별자, 텍스트·설명·resourceId, clickable·editable, 화면 픽셀 기준 bounds를 기록한다. 노드 수·문자 수에 상한을 두고 잘림을 표시한다. 비밀번호·OTP를 마스킹하고 보안 창에서는 멈춘다. 화면의 문구는 관찰 데이터로만 전달한다.
- 모델은 한 번에 `LAUNCH_APP`, `CLICK`, `TYPE`, `SCROLL`, `BACK`, `WAIT`, `ASK_USER`, `DONE` 중 하나를 제안한다. 허용한 앱과 최신 관찰에 대해서만 실행한다. CLICK은 가능하면 노드의 `ACTION_CLICK`을 사용하고 필요한 경우 동일 관찰의 `(x,y)`에 `dispatchGesture()`를 사용한다. 스크롤은 범위와 시간을 제한한 제스처로, 입력은 편집 노드의 `ACTION_SET_TEXT`로 수행한다. 이벤트 기반 화면 안정화와 시간 제한을 사용한다.
- Worker의 로컬 규칙이 실행 직전에 민감도를 판단한다. 결제·구매·송금·이체·탈퇴·삭제·메시지 전송은 버튼 라벨, 화면 맥락, 대상, 금액, 수신자를 함께 점검한다. 좌표·스크롤·뒤로가기 등 다른 액션으로 동일 효과가 날 때도 승인 규칙을 적용한다. 대상의 효과를 식별할 수 없으면 직접 조작을 요청한다.
- 민감 동작은 `PENDING_APPROVAL`로 일시 정지한다. 원래 폰에 앱·대상·효과·해당 금액이나 수신인을 표시하고 한 번만 쓸 수 있는 동작별 승인을 받는다. 모델의 자기 승인과 질문 답변은 승인 근거가 될 수 없다. Worker는 승인된 화면과 현재 화면을 다시 대조한다. 변경·거절·만료·취소 시 해당 제스처를 폐기한다.
- 최대 20개의 모델 액션 안에서 완료한다. 실패한 시도와 WAIT도 예산에 포함하고 재연결로 예산을 초기화하지 않는다. 반복 상태와 기한 초과는 이유를 담아 종료한다. 터치 직후 응답이 끊겨 결과를 확정할 수 없으면 `OUTCOME_UNKNOWN`으로 멈춘다.
- Worker 세션은 사용자가 전면에서 시작한다. 종료 버튼과 알림을 제공한다. 작업 중 시간 제한 웨이크록을 잡고, Wi-Fi 복구 시 지터를 넣은 지수 백오프로 WSS를 다시 연결한다. 보안 키가드가 나타나면 공기계에서 본인이 해제한 뒤 화면을 다시 관찰한다. 24시간 동작 여부는 실제 기종에서 측정한다.

## 구현 순서와 완료 기준

| 단계 | 구현 범위 | 확인할 결과 |
| --- | --- | --- |
| 1 | 모노레포, Wrapper, Android 빌드 파일, Manifest, 접근성 XML, Custom GPT용 OpenAPI 초안 | 새 체크아웃에서 디버그 APK 빌드. 런처·서비스 등록과 OpenAPI 3.1 참조 검증. |
| 2 | `AgentAccessibilityService.kt`, 경량 트리, 노드 클릭·제스처·입력, API별 캡처 | 로컬 테스트 화면에서 클릭과 스크롤을 재현. 관찰 뒤 화면 전환, 보안 필드, 대상 앱 이탈 시 중단 확인. |
| 3 | `LLMProvider`, `ChatGptPlanProvider`, `OfficialApiProvider`, `AgentEngine.kt`, 승인 대기 | 20스텝 종료, 승인 전 터치 0회, 중복 승인 1회 이하, 180초 만료와 금액·원문 버튼명 변경 시 무터치 종료를 검사한다. 실제 계정 연동 검증은 별도로 표시. |
| 4 | Cloudflare Relay, 사용자 OAuth, 페어링, `RelayClient.kt`, 기기별 상태·승인 저장 | 다른 소유자의 명령 조회·승인 거절. 재연결과 재시작 시 명령 중복 제거, 취소, 오프라인 상태 확인. |
| 5 | Compose의 두 모드, 공식 로그인, QR/코드, 실시간 로그·승인 알림, GitHub README·APK 배포 준비 | 두 실기기에서 무해한 검색 결과가 돌아오는지 확인. 삭제·결제는 테스트 화면에서 승인·거절·만료를 재현. |

각 단계는 해당 범위만 구현하고 산출물, 실행한 검증, 실기기가 필요한 항목을 구분해 보고하라. 최종 README에는 Mermaid 구조도, 공기계 권한과 선택적 배터리 설정, Custom GPT 연결 가이드, 이용약관과 Google Play의 접근성 자동화 제한을 담아라. 설계 제안을 먼저 제시하고 다섯 단계 모두 구현하라. 무료 한도·자정 리셋·보관 만료·소유권을 로컬 Wrangler에서 검증한 뒤 실제 Relay와 서명한 APK를 배포하라.

## 글로벌 컨트롤러와 공기계 화면

Android 10 이상에서 Worker를 실행하고 iOS·Android·PC에서는 같은 Relay가 서빙하는 PWA나 ChatGPT Actions를 사용한다. 영문 기본과 한국어 리소스, 수동 언어 전환, 현지 시각의 카운트다운을 제공한다. 각 모델 액션에 작업 언어의 `display_status`를 포함하고 원문 버튼명·금액에 묶인 승인을 확인한다. 공기계에는 4단계 초기 설정·Material 3·진행 단계와 중지 버튼이 있는 시스템 알림·번인 방지 대기 화면을 둔다.

Hibernation API, 자동 ping/pong, UTC 날짜별 요청·SQLite 쓰기·모델 호출 계측, 24시간 보관 알람, 소유자별 `/status`를 구현한다. 연결된 기기의 절전 표시는 유휴 추정임을 UI에 밝힌다. PWA는 비공개 작업 데이터를 캐싱하지 않는다. 문서는 EN/KO, 프로젝트 라이선스는 AGPL-3.0-only, 후원 계정은 템플릿으로 제공한다.
