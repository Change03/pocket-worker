import test from "node:test";
import assert from "node:assert/strict";
import { createHash, randomBytes, randomUUID } from "node:crypto";
import { spawn, execFileSync } from "node:child_process";
import { createServer } from "node:net";
import { mkdtemp } from "node:fs/promises";
import { tmpdir } from "node:os";
import { resolve, join } from "node:path";
import { setTimeout as pause } from "node:timers/promises";
import WebSocket from "ws";
import { utcDay } from "../src/usage.js";

const random = () => randomBytes(32).toString("base64url");
const sha = text => createHash("sha256").update(text).digest("base64url");
async function port() {
  const s = createServer();
  await new Promise(done => s.listen(0, "127.0.0.1", done));
  const n = s.address().port;
  await new Promise(done => s.close(done));
  return n;
}

test("UTC day changes at 09:00 in Korea", () => {
  assert.equal(utcDay(Date.parse("2026-12-05T08:59:59+09:00")), "2026-12-04");
  assert.equal(utcDay(Date.parse("2026-12-05T09:00:00+09:00")), "2026-12-05");
});

test("local Wrangler relay", { timeout: 150000 }, async t => {
  const p = await port(), inspector = await port(), base = "http://127.0.0.1:" + p;
  const admin = random(), setup = random(), gptSecret = random(), temp = await mkdtemp(join(tmpdir(), "pocket-worker-"));
  const cli = spawn(process.execPath, [resolve("node_modules/wrangler/bin/wrangler.js"), "dev", "--local",
    "--config", "test/wrangler.jsonc", "--ip","127.0.0.1","--port",String(p),"--inspector-port",String(inspector),
    "--persist-to",temp,"--var","RELAY_SIGNING_KEY:" + random(),"--var","USAGE_ADMIN_KEY:" + admin,"--var","OWNER_SETUP_KEY:" + setup,
    "--var","GPT_CLIENT_ID:gpt-test","--var","GPT_CLIENT_SECRET:"+gptSecret],
    { windowsHide:true, env:{ ...process.env, WRANGLER_SEND_METRICS:"false", CI:"true" }, stdio:["ignore","pipe","pipe"] });
  let log = "";
  cli.stdout.on("data", x => { log = (log + x).slice(-4000); });
  cli.stderr.on("data", x => { log = (log + x).slice(-4000); });
  t.after(() => {
    if (cli.exitCode !== null) return;
    if (process.platform === "win32") { try { execFileSync("taskkill", ["/PID",String(cli.pid),"/T","/F"], {stdio:"ignore",windowsHide:true}); } catch {} }
    else cli.kill("SIGTERM");
  });
  let ready = false;
  for (let i = 0; i < 100 && cli.exitCode === null; i++) {
    try { if ((await fetch(base + "/_test/ready")).ok) { ready = true; break; } } catch {}
    await pause(250);
  }
  assert.ok(ready, log.replace(/(RELAY_SIGNING_KEY|OWNER_SETUP_KEY|USAGE_ADMIN_KEY)[^\n]*/g, "[binding]"));
  const req = (path, token, data, method) => fetch(base + path, { signal:AbortSignal.timeout(7000), method: method || (data === undefined ? "GET" : "POST"),
    headers: { ...(token ? {Authorization:"Bearer " + token} : {}), "Content-Type":"application/json" },
    body: data === undefined ? undefined : JSON.stringify(data) }).catch(e => { throw Error("HTTP " + path + " " + e.name + ": " + e.message); });
  const result = async (response, expected = 200) => { const r = await response; const body = await r.json(); assert.equal(r.status,expected,JSON.stringify(body)); return body; };
  let token, device, peer, socket, next, command, goal;

  await t.test("native OAuth PKCE, one-use grant, two-sided pairing and authenticated upgrade", async () => {
    const verifier = random(), redirect = "http://127.0.0.1:14551/relay-callback";
    const q = new URLSearchParams({client_id:"pocket-worker-android",response_type:"code",state:"test-state",redirect_uri:redirect,
      code_challenge:sha(verifier),code_challenge_method:"S256"});
    const form = await fetch(base + "/oauth/authorize?" + q);
    assert.equal(form.status,200);
    const cookies = form.headers.get("set-cookie").split(";")[0];
    const decision = await fetch(base + "/oauth/owner", {method:"POST",headers:{ Cookie:cookies, Origin:base },body:new URLSearchParams({key:setup}), redirect:"manual"});
    assert.equal(decision.status,302);
    const callback = new URL(decision.headers.get("location"));
    assert.equal(callback.searchParams.get("state"),"test-state");
    const grant = new URLSearchParams({grant_type:"authorization_code",client_id:"pocket-worker-android",
      code:callback.searchParams.get("code"),redirect_uri:redirect,code_verifier:verifier});
    token = (await result(fetch(base + "/oauth/token",{method:"POST",body:grant}))).access_token;
    assert.equal((await fetch(base + "/oauth/token",{method:"POST",body:grant})).status,401);
    const pair = await result(req("/device/pairings",null,{name:"Test phone"}),201);
    const claim = await result(req("/controller/pairings/claim",token,{ticket:pair.ticket}));
    const proof = await result(req("/device/pairings/" + pair.pairingId,pair.secret));
    assert.equal(proof.phrase,claim.phrase);
    peer = await result(req("/device/pairings/" + pair.pairingId + "/confirm",pair.secret,{}));
    device = peer.deviceId;
    assert.equal((await req("/v1/devices",peer.access_token)).status,401);
    socket = new WebSocket(base.replace("http:","ws:") + "/v1/worker/socket",{headers:{Authorization:"Bearer " + peer.access_token}});
    const waiting = [], frames = [];
    socket.on("message", raw => { const x = String(raw); const value = x === "pong" ? x : JSON.parse(x); if (waiting.length) waiting.shift()(value); else frames.push(value); });
    next = () => frames.length ? Promise.resolve(frames.shift()) : new Promise((ok,fail) => {
      const timeout = setTimeout(() => fail(Error("frame timeout")),5000);
      waiting.push(v => { clearTimeout(timeout); ok(v); });
    });
    await new Promise((ok,fail) => { socket.once("open",ok); socket.once("error",fail); });
    t.after(() => socket.terminate());
    assert.equal((await result(req("/v1/devices",token))).devices[0].online,true);
  });
  if (!socket || socket.readyState !== 1) return;
  await t.test("PWA assets, HttpOnly PKCE login, same-origin mutations, worker and owner dashboard scopes", async () => {
    const home=await fetch(base+"/");
    assert.match(await home.text(),/apple-touch-icon/);
    assert.equal((await (await fetch(base+"/manifest.json")).json()).display,"standalone");
    const start=await fetch(base+"/web/login?lang=en",{redirect:"manual"});
    assert.equal(start.status,303);
    const flow=start.headers.getSetCookie()[0].split(";")[0];
    const auth=await fetch(new URL(start.headers.get("location"),base));
    assert.match(await auth.text(),/Personal relay key/);
    const owner=await fetch(base+"/oauth/owner",{method:"POST",redirect:"manual",headers:{Origin:base,Cookie:auth.headers.getSetCookie()[0].split(";")[0]},body:new URLSearchParams({key:setup})});
    const cb=await fetch(owner.headers.get("location"),{redirect:"manual",headers:{Cookie:flow}});
    assert.equal(cb.status,303);
    const cookies=cb.headers.getSetCookie().filter(c=>c.includes("__Host-pw_access=")||c.includes("__Host-pw_refresh="));
    assert.equal(cookies.length,2);
    for (const c of cookies) assert.match(c,/Secure; HttpOnly; SameSite=Lax/);
    const jar=cookies.map(c=>c.split(";")[0]).join("; ");
    const status=await result(fetch(base+"/status",{headers:{Cookie:jar}}));
    assert.equal(status.devices[0].connection,"online");
    assert.ok(status.reset_at_utc.endsWith("T00:00:00.000Z"));
    assert.equal(status.limits.daily_sqlite_writes,100000);
    const own=await result(fetch(base+"/status",{headers:{Authorization:"Bearer "+peer.access_token,"X-Pocket-Role":"worker"}}));
    assert.deepEqual(own.devices.map(d=>d.deviceId),[device]);
    const alien=(await result(req("/_test/other-owner"))).token;
    assert.deepEqual((await result(req("/status",alien))).devices,[]);
    assert.equal((await fetch(base+"/v1/commands",{method:"POST",headers:{Cookie:jar,Origin:"https://invalid.example"},body:"{}"})).status,403);
    assert.equal((await fetch(base+"/web/refresh",{method:"POST",headers:{Cookie:jar,Origin:base}})).status,204);
    assert.equal((await fetch(base+"/web/refresh",{method:"POST",headers:{Cookie:jar,Origin:base}})).status,401);
  });
  await t.test("Custom GPT confidential client, exact redirect and scoped bearer", async () => {
    const callback="https://chatgpt.com/aip/g-localfixture/oauth/callback";
    const form=new URLSearchParams({key:setup,callback});
    assert.equal((await fetch(base+"/setup/gpt",{method:"POST",headers:{Origin:base},body:form})).status,200);
    const q=new URLSearchParams({client_id:"gpt-test",redirect_uri:callback,response_type:"code",scope:"devices.read",state:"nonce"});
    const auth=await fetch(base+"/oauth/authorize?"+q);
    assert.equal(auth.status,200);
    const ok=await fetch(base+"/oauth/owner",{method:"POST",headers:{Origin:base,Cookie:auth.headers.get("set-cookie").split(";")[0]},
      body:new URLSearchParams({key:setup}),redirect:"manual"});
    const location=new URL(ok.headers.get("location"));
    assert.equal(location.origin+location.pathname,callback);
    const grant=await result(fetch(base+"/oauth/token",{method:"POST",headers:{Authorization:"Basic "+Buffer.from("gpt-test:"+gptSecret).toString("base64")},
      body:new URLSearchParams({grant_type:"authorization_code",code:location.searchParams.get("code"),redirect_uri:callback})}));
    assert.equal((await result(req("/v1/devices",grant.access_token))).devices.length,1);
    assert.equal((await req("/v1/commands",grant.access_token,{})).status,403);
    q.set("redirect_uri","https://example.org/callback");
    assert.equal((await fetch(base+"/oauth/authorize?"+q)).status,400);
  });
  await t.test("text ping auto-response bypasses message handler and SQLite writes", async () => {
    const before = await result(req("/v1/usage",token));
    for (let i=0; i<20; i++) { socket.send("ping"); assert.equal(await next(),"pong"); }
    const after = await result(req("/v1/usage",token));
    assert.deepEqual(after,before);
  });
  await t.test("deduplication, metered GPT attempts, bounded payloads and one-shot approval", async () => {
    goal = { deviceId:device, requestId:randomUUID(), goal:"테스트 화면에서 상품 이름을 읽어줘", language:"ko" };
    command = (await result(req("/v1/commands",token,goal),202)).commandId;
    const received=await next();assert.equal(received.type,"COMMAND");assert.equal(received.language,"ko");
    const other=(await result(req("/_test/other-owner"))).token;
    assert.deepEqual((await result(req("/v1/devices",other))).devices,[]);
    assert.equal((await req("/v1/commands/"+command,other)).status,404);
    assert.equal((await result(req("/v1/commands",token,goal),202)).commandId,command);
    const at = await result(req("/v1/usage",token));
    await result(req("/v1/commands/" + command,token));
    const poll = await result(req("/v1/usage",token));
    assert.equal(poll.daily_requests - at.daily_requests,1);
    assert.equal(poll.daily_sqlite_writes - at.daily_sqlite_writes,1);
    const callId = randomUUID();
    for (let i=0;i<2;i++) {
      socket.send(JSON.stringify({type:"MODEL_CALL",commandId:command,callId}));
      assert.equal((await next()).type,"MODEL_CALL_ACK");
    }
    assert.equal((await result(req("/v1/usage",token))).daily_gpt_calls - at.daily_gpt_calls,1);
    socket.send(JSON.stringify({type:"REPORT",screenshot:"x".repeat(25000)}));
    assert.equal((await next()).code,"FRAME_SIZE");
    socket.send(JSON.stringify({type:"REPORT",uiTree:[{}]}));
    assert.equal((await next()).code,"INVALID_FIELDS");
    const gate = {approvalId:randomUUID(),observationId:randomUUID(),actionDigest:"a".repeat(64),summary:"테스트 상품 100원"};
    function report(seq,state,extra={}) { socket.send(JSON.stringify({type:"REPORT",commandId:command,seq,step:1,state,summary:state,...extra})); }
    report(1,"PENDING_APPROVAL",{display_status:"결제 전 확인",pending:{...gate,button_label:"100원 결제"}}); assert.equal((await next()).type,"ACK");
    const gated=await result(req("/v1/commands/"+command,token));
    assert.equal(Date.parse(gated.pendingApproval.expiresAt)-Date.parse(gated.updatedAt),180000);
    assert.equal(gated.pendingApproval.button_label,"100원 결제");
    assert.equal(gated.history.at(-1).display_status,"결제 전 확인");
    report(2,"DONE",{result:"skip"}); assert.equal((await next()).code,"HUMAN_RESPONSE_REQUIRED");
    const path = "/v1/commands/" + command + "/approvals/" + gate.approvalId;
    const answer = {decision:"APPROVE",observationId:gate.observationId,actionDigest:gate.actionDigest};
    assert.equal((await req(path,token,{...answer,actionDigest:"b".repeat(64)})).status,409);
    await result(req(path,token,answer),202); assert.equal((await next()).type,"APPROVAL_DECISION");
    await result(req(path,token,answer),202);
    report(2,"DONE",{result:"확인 완료"}); assert.equal((await next()).type,"ACK");
    const status = await result(req("/v1/commands/" + command,token));
    assert.equal(status.result,"확인 완료");
    const stored = await result(req("/_test/inspect?id=" + command));
    assert.equal(stored.due - JSON.parse(stored.data).updated,86_400_000);
    const totals = await result(req("/admin/usage",admin));
    assert.equal(totals.daily_gpt_calls,1); assert.ok(totals.daily_requests > poll.daily_requests);
  });
  await t.test("approval alarm stops the worker, removes the card and rejects late decisions", async () => {
    const id=(await result(req("/v1/commands",token,{...goal,requestId:randomUUID()}),202)).commandId;
    assert.equal((await next()).type,"COMMAND");
    const pending={approvalId:randomUUID(),observationId:randomUUID(),actionDigest:"d".repeat(64),summary:"Test purchase",button_label:"Buy"};
    socket.send(JSON.stringify({type:"REPORT",commandId:id,seq:1,state:"PENDING_APPROVAL",step:1,summary:"Review",pending}));
    assert.equal((await next()).type,"ACK");
    await result(req("/_test/age-approval?id="+id));
    const stop=await next();assert.equal(stop.reason,"APPROVAL_EXPIRED");
    const expired=await result(req("/v1/commands/"+id,token));
    assert.equal(expired.state,"EXPIRED");assert.equal(expired.pendingApproval,undefined);
    assert.equal((await req("/v1/commands/"+id+"/approvals/"+pending.approvalId,token,{decision:"APPROVE",observationId:pending.observationId,actionDigest:pending.actionDigest})).status,410);
  });
  await t.test("actual alarm expires active job and deletes terminal job, history and request ID", async () => {
    async function ageAndWait(job, predicate) {
      await result(req("/_test/age?id=" + job));
      for (let i=0; i<40; i++) { await pause(250); const r = await result(req("/_test/inspect?id=" + job)); if (predicate(r)) return; }
      assert.fail("alarm did not run");
    }
    await ageAndWait(command,r => !r.data);
    const active = (await result(req("/v1/commands",token,{...goal,requestId:randomUUID()}),202)).commandId;
    assert.equal((await next()).type,"COMMAND");
    await ageAndWait(active,r => r.data && JSON.parse(r.data).state === "EXPIRED");
    await ageAndWait(active,r => !r.data);
    assert.ok((await result(req("/v1/usage",token))).alarm_invocations >= 3);
  });
  await t.test("SQLite counters begin at zero at UTC midnight without waking idle objects", async () => {
    const {yesterday,reset,today} = await result(req("/_test/midnight"));
    assert.equal(yesterday.daily_gpt_calls,1);
    assert.deepEqual([reset.daily_requests,reset.daily_sqlite_writes,reset.daily_gpt_calls],[0,0,0]);
    assert.deepEqual([today.daily_requests,today.daily_sqlite_writes,today.daily_gpt_calls],[1,1,0]);
    assert.notEqual(yesterday.day,today.day);
  });

  await t.test("code sign-in requires physical confirmation and only grants the paired device", async () => {
    const worker = await result(req("/device/pairings",null,{name:"Code-only phone"}),201);
    const verifier=random(), native="http://127.0.0.1:18544/relay-callback";
    const params=new URLSearchParams({client_id:"pocket-worker-android",response_type:"code",state:"code-state",redirect_uri:native,
      code_challenge:sha(verifier),code_challenge_method:"S256",ui_locales:"ko"});
    async function begin() {
      const form=await fetch(base+"/oauth/authorize?"+params);
      assert.match(await form.text(),/공기계 페어링 코드/);
      return {Origin:base,Cookie:form.headers.getSetCookie()[0].split(";")[0]};
    }
    const headers=await begin();
    const send=(path,form,h=headers)=>fetch(base+path,{method:"POST",headers:h,body:new URLSearchParams(form),redirect:"manual"});
    const checkStatus=(h=headers)=>fetch(base+"/oauth/pair/status",{headers:h,redirect:"manual"});
    const wrong=await send("/oauth/owner",{key:worker.code});
    assert.equal(wrong.status,401);assert.match(await wrong.text(),/개인 Relay 키가 맞지/);
    assert.equal((await send("/oauth/pair",{digits:worker.code,ticket:"wrong"})).status,404);
    assert.equal((await send("/oauth/pair",{digits:worker.code,ticket:worker.ticket},{...headers,Origin:"https://unrelated.invalid"})).status,403);
    assert.equal((await send("/oauth/pair",{digits:worker.code,ticket:worker.ticket})).status,302);
    const waiting=await checkStatus();assert.equal(waiting.status,200);assert.equal(waiting.headers.get("location"),null);
    const proof=await result(req("/device/pairings/"+worker.pairingId,worker.secret));
    assert.ok((await waiting.text()).includes(proof.phrase));
    const stranger=await begin();
    assert.equal((await send("/oauth/pair",{digits:worker.code},stranger)).status,404);
    const peer=await result(req("/device/pairings/"+worker.pairingId+"/confirm",worker.secret,{}));
    const finished=await checkStatus();assert.equal(finished.status,302);
    const callback=new URL(finished.headers.get("location"));assert.equal(callback.searchParams.get("state"),"code-state");
    const tokenForm=new URLSearchParams({client_id:"pocket-worker-android",grant_type:"authorization_code",code:callback.searchParams.get("code"),redirect_uri:native,code_verifier:verifier});
    const grant=await result(fetch(base+"/oauth/token",{method:"POST",body:tokenForm}));
    const visible=await result(req("/v1/devices",grant.access_token));
    assert.deepEqual(visible.devices.map(d=>d.deviceId),[peer.deviceId]);
    assert.equal((await checkStatus()).status,400);
    const second=await result(req("/device/pairings",peer.access_token,{name:"Same phone"}),201);
    assert.equal((await send("/oauth/pair",{digits:second.code},stranger)).status,302);
    const same=await result(req("/device/pairings/"+second.pairingId+"/confirm",second.secret,{}));
    assert.equal(same.deviceId,peer.deviceId);
    assert.equal((await checkStatus(stranger)).status,302);
  });
});
