# Pocket Worker 화면과 데이터 계약

## 화면 흐름

```mermaid
flowchart TD
    I[iPhone · Android · PC] --> W[모바일 웹 / 설치형 PWA]
    I --> C[ChatGPT Action]
    W --> P[로그인 → 코드 또는 QR → 공기계에서 일치 문구 확인]
    P --> H[홈 · 공기계 선택]
    H --> D[연결 상태 · 오늘 사용량 · 현지 초기화 시각]
    H --> J[직접 제어 · 현재 화면의 항목과 입력칸]
    H --> K[피클 연결 링크 복사]
    K --> J
    C --> R[기존 Cloudflare Worker + SQLite Durable Object]
    W --> R
    R <-->|인증된 WebSocket| F[Android 10+ 공기계]
    F --> O[접근성 권한 → 공기계 등록 → 세션 시작]
    F --> S[화면 관찰 · 단일 액션 · 알림창에서 중지]
    F --> B[대기 화면 · 배터리 잔량과 온도]
```

| 화면 | 표시와 동작 |
| --- | --- |
| 첫 방문 | 브라우저 언어 감지, 상단 EN/한국어, iOS 첫 방문 안내. 홈 화면 설치 시 같은 origin에서 세션 복구. |
| 페어링 | 공기계의 QR은 티켓을 URL fragment에 담는다. 원래 폰은 6자리 또는 QR로 claim을 요청하고, 5분 안에 공기계에서 문구를 대조해 승인하면 해당 기기 전용 로그인이 완료된다. |
| 웹 홈 | 승인 요청이 맨 위. 대상 기기, 원문 버튼명, 화면에서 얻은 요약·금액, 남은 유효 시간, 승인과 즉시 취소. |
| 작업 | 대화에서 공기계에 설치된 앱의 이름을 말하면 앱을 열고 단계·자연어 상태·소요 시간·결과를 표시한다. 연결이 복구되면 서버 상태를 다시 읽는다. |
| Android | 시스템/영어/한국어, 라이트·다크, 다음 작업이 보이는 홈과 모델·원래 폰·접근성·배터리 상태 카드, 실행·대기 대시보드. 공기계 알림창은 진행 단계와 중지 버튼을 표시한다. 세션 화면에서도 중지할 수 있다. |

## GET /status

Controller는 자신의 소유권으로, Worker는 기기 전용 토큰으로 조회한다. Worker 응답에는 자기 기기만 포함한다. 사용률 분모는 Cloudflare Free의 일일 한도이고 분자는 해당 소유자 Object가 관측한 수치다. 계정 전체 청구 수치는 Cloudflare 대시보드에서 확인한다.

```json
{
  "server_time": "2026-12-05T00:15:00.000Z",
  "day": "2026-12-05",
  "reset_at_utc": "2026-12-06T00:00:00.000Z",
  "seconds_until_reset": 85500,
  "daily_requests": 120,
  "daily_sqlite_writes": 310,
  "daily_gpt_calls": 7,
  "limits": {"daily_requests": 100000, "daily_sqlite_writes": 100000},
  "estimated_percent": {"daily_requests": 0.12, "daily_sqlite_writes": 0.31},
  "scope": "owner",
  "devices": [{"deviceId": "0e0de6d4-4ebc-4076-9f0c-367e88228b1b", "displayName": "Pixel", "connection": "hibernating", "last_activity_at": "2026-12-05T00:10:00.000Z"}],
  "jobs": []
}
```

기기 연결이 없으면 `offline`, 연결 직후나 최근 60초 이내 업무 이벤트가 있으면 `online`, 연결 상태로 60초간 업무 이벤트가 없으면 `hibernating`으로 표시한다. 마지막 값은 유휴 추정이다. 자동 ping/pong은 활동 시간을 갱신하지 않는다. 자정 전후 판정은 서버의 UTC 날짜를 사용하고 카운트다운은 클라이언트에서 진행한다.

## 언어와 기록

Android는 `res/values/strings.xml`(EN), `res/values-ko/strings.xml`(KO)를 사용한다. 웹은 `relay-server/web/i18n.js`에서 언어와 접근성 레이블을 관리한다. 영어가 기본이며 브라우저 또는 기기의 한국어 설정을 따른다. 수동 선택은 해당 클라이언트에 저장한다.

작업 생성 시 `language`를 고정하고 LLM 입력에 `ui_language`를 전달한다. 각 액션에 최대 180자의 `display_status`가 필요하다. 실행 상태, 버튼명, 승인 ID와 화면 해시는 공기계가 독립적으로 결정한다. 타임라인은 단계·시각·경과 시간·짧은 문구만 저장하고 최종 상태 후 24시간이 지나면 작업과 함께 정리한다.

승인은 최대 180초 또는 남은 작업 기한까지 유효하다. 만료 시 버튼을 비활성화하고 Relay 알람이 Worker에 취소를 보낸다. 승인 후에는 원래 노드, 실제 버튼명, 화면 해시가 전부 일치해야 한다. 대상이 바뀌면 실행 중인 작업을 종료한다. 웹 화면이 보일 때 RUNNING·PENDING_APPROVAL 상태에서만 푸시가 2.5초간 없을 때 단일 작업을 보완 조회한다. 백그라운드에서는 타이머와 진행 중인 조회를 중단하고 복귀 때 상태를 한 번 받는다.
