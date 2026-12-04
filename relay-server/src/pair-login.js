import { check, digest, random } from "./common.js";

export const deviceOwner = id => "paired-device:" + id;
export const isDeviceOwner = owner => owner.startsWith("paired-device:");

export function loginPage(cfg, flow, error = "") {
  const ko = flow.ko;
  const t = (en, kr) => ko ? kr : en;
  const message = error === "key" ? t("The personal relay key did not match. To pair a phone, use the six-digit code above.", "개인 Relay 키가 맞지 않습니다. 폰을 연결하려면 위에 공기계의 6자리 코드를 입력하세요.") :
    error === "limit" ? t("Too many attempts. Try again in one minute.", "요청이 많습니다. 1분 뒤 다시 시도하세요.") :
    error ? t("This code is unavailable. Get a new code on the worker and try again.", "만료되었거나 사용 중인 코드입니다. 공기계에서 새 코드를 받아 입력하세요.") : "";
  const direct = "<form method=post action='/oauth/pair' id='device-pair'><label>"+t("Pairing code","공기계 페어링 코드")+"<input id='digits' name='digits' inputmode=numeric pattern='[0-9]{6}' maxlength=6 required autocomplete=off placeholder='000000'></label><input type=hidden name=ticket id=ticket><button>"+t("Connect device","기기 연결")+"</button></form>";
  const personal = cfg.OWNER_SETUP_KEY ? "<details"+(error==="key"?" open":"")+"><summary>"+t("Use a personal relay key","개인 Relay 키로 로그인")+"</summary><form method=post action='/oauth/owner'><label>"+t("Personal relay key","개인 Relay 연결 키")+"<input required type=password name=key autocomplete=current-password></label><button>"+t("Connect to my devices","내 기기 제어 허용")+"</button></form></details>" : "";
  const identity = cfg.OPENAI_IDENTITY_CLIENT_ID ? "<p><a href='/oauth/identity'>"+t("Continue with ChatGPT","ChatGPT로 계속")+"</a></p>" : "";
  return "<h2>"+t("Pair your Android phone","공기계 연결")+"</h2><p>"+t("Enter the code on the worker. You will confirm the same phrase on both screens.", "공기계 화면에 뜬 코드를 입력하세요. 다음 화면에서 두 기기의 확인 문구를 비교합니다.")+"</p>"+direct+(message?"<p role=alert>"+message+"</p>":"")+personal+identity+"<script src='/pair-login.js' defer></script>";
}

export async function claimForLogin(registry, flowKey, flow, form, ip) {
  await registry.limit("claim:" + ip, 6);
  await registry.limit("public-claim", 60);
  const digits = form.get("digits") || "", ticket = form.get("ticket") || "";
  const p = /^\d{6}$/.test(digits) && registry.get("p:" + digits);
  check(p && (!ticket || await digest(ticket) === p.ticket) &&
    (!p.owner || p.loginFlow === flowKey), 404, "PAIRING_UNAVAILABLE");
  if (!p.owner) {
    p.owner = deviceOwner(p.deviceId);
    p.label = flow.ko ? "페어링 중인 컨트롤러" : "Pairing controller";
    p.phrase = random().slice(0, 8);
    p.loginFlow = flowKey;
    await registry.put("p:" + digits, p, p.expires);
  }
  flow.pair = digits;
  await registry.put("f:" + flowKey, flow, flow.until);
}

export function waitingPage(p, ko) {
  const t = (en, kr) => ko ? kr : en;
  return "<h2>"+t("Confirm on your worker","공기계에서 연결을 확인하세요")+"</h2><p>"+
    t("Match this phrase, then tap the confirmation on the Android worker. This page will update.", "아래 문구가 같으면 공기계에서 ‘이 원래 폰과 연결’을 누르세요. 이 화면은 자동으로 갱신됩니다.")+
    "</p><strong id=phrase>"+p.phrase+"</strong><p><a id=check href='/oauth/pair/status'>"+t("Check now","지금 확인")+"</a></p><script src='/pair-login.js' defer></script>";
}
