import test from "node:test";
import assert from "node:assert/strict";
import { randomBytes, randomUUID } from "node:crypto";
import { spawn, execFileSync } from "node:child_process";
import { on, once } from "node:events";
import { mkdtemp } from "node:fs/promises";
import { createServer } from "node:net";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import WebSocket from "ws";

async function freePort() {
  const server=createServer();
  await new Promise(ready=>server.listen(0,"127.0.0.1",ready));
  const {port}=server.address();
  await new Promise(done=>server.close(done));
  return port;
}
const secret=()=>randomBytes(32).toString("base64url");
const cookies=r=>r.headers.getSetCookie().map(c=>c.split(";")[0]).join("; ");
const auth=token=>({Authorization:"Bearer "+token});
async function data(response,status=200) {
  const r=await response;
  if(!r.headers.get("Content-Type")?.includes("application/json"))assert.fail("HTTP "+r.status+" "+(await r.text()).slice(0,190));
  const body=await r.json();
  assert.equal(r.status,status,body.code);
  return body;
}

test("device-code login replaces the old identity and opens only direct phone controls", {timeout:90000},async t=>{
  const port=await freePort(), base="http://127.0.0.1:"+port, proof=secret();
  const dir=await mkdtemp(join(tmpdir(),"pocket-direct-"));
  const cli=spawn(process.execPath,[resolve("node_modules/wrangler/bin/wrangler.js"),"dev","--local","--ip","127.0.0.1",
    "--port",String(port),"--inspector-port",String(await freePort()),"--persist-to",dir,"--var","SETUP_CODE:"+proof],
    {windowsHide:true,stdio:"ignore",env:{...process.env,WRANGLER_SEND_METRICS:"false",CI:"true"}});
  t.after(async()=>{
    if(cli.exitCode!==null)return;
    const exit=once(cli,"exit");
    if(process.platform==="win32")execFileSync("taskkill",["/pid",String(cli.pid),"/t","/f"],{windowsHide:true,stdio:"ignore"});
    else cli.kill("SIGTERM");
    await exit;
  });
  const get=(path,headers={})=>fetch(base+path,{headers,redirect:"manual"});
  const post=(path,body,headers={})=>fetch(base+path,{method:"POST",redirect:"manual",headers:{Origin:base,"Content-Type":"application/json",...headers},body:JSON.stringify(body)});
  const form=(path,values,headers={})=>fetch(base+path,{method:"POST",redirect:"manual",headers:{Origin:base,...headers},body:new URLSearchParams(values)});
  for(let i=0;i<120;i++){try{if((await get("/health")).ok)break;}catch{}await sleep(200);}
  const configured=await form("/setup",{proof,password:secret()});assert.equal(configured.status,303);
  const admin={Cookie:cookies(configured)};
  const landing=await get("/");
  assert.equal(landing.headers.get("Referrer-Policy"),"same-origin");
  const home=await landing.text();
  assert.match(home,/action="\/web\/pair"/);assert.doesNotMatch(home,/id="commandform"/);
  const page=await get("/control");assert.equal(page.status,200);
  const markup=await page.text();assert.match(markup,/id="screen-controls"/);assert.doesNotMatch(markup,/<textarea|Run on Spare Phone|id="approve"/i);

  async function register(name){
    const {payload}=await data(post("/web/worker-invites",{},admin),201);
    const ticket=new URLSearchParams(new URL(payload).hash.slice(1)).get("ticket");
    return data(post("/device/register",{name,ticket,verifier:secret()}));
  }
  async function pair(peer,old,qr){
    const p=await data(post("/device/pairings",{name:"Test phone"},auth(peer.access_token)),201);
    const fields={digits:p.code,language:"ko",...(qr?{ticket:p.ticket}:{})};
    assert.equal((await form("/web/pair",fields,{...old,Origin:"https://unrelated.invalid"})).status,403);
    const login=await form("/web/pair",fields,old);assert.equal(login.status,303);
    assert.equal(login.headers.get("location"),"/oauth/pair/status");
    const flow={Cookie:cookies(login)+"; "+old.Cookie};
    const before=await get("/oauth/pair/status",flow);assert.equal(before.status,200);
    const offered=await data(get("/device/pairings/"+p.pairingId,auth(p.secret)));
    assert.ok((await before.text()).includes(offered.phrase));
    await data(post("/device/pairings/"+p.pairingId+"/confirm",{},auth(p.secret)));
    const grant=await get("/oauth/pair/status",flow);assert.equal(grant.status,302);
    const cb=new URL(grant.headers.get("location"),base);
    const loggedIn=await get(cb.pathname+cb.search,flow);assert.equal(loggedIn.status,303);
    assert.equal(loggedIn.headers.get("location"),"/control#paired");
    return {Cookie:cookies(loggedIn)};
  }
  const a=await register("First"), b=await register("Second");
  const first=await pair(a,admin,false), second=await pair(b,first,true);
  const endpoint="/v1/direct-sessions";
  const list=await data(get(endpoint,second));
  assert.equal(list.can_manage,false);assert.deepEqual(list.devices.map(d=>d.deviceId),[b.deviceId]);
  assert.deepEqual(await data(get("/status",second)),{direct_session:true});
  const refreshed=await post("/web/refresh",{},second);assert.equal(refreshed.status,204);
  const controller={Cookie:cookies(refreshed)};
  assert.deepEqual((await data(get(endpoint,controller))).devices.map(d=>d.deviceId),[b.deviceId]);
  assert.equal((await post("/jobs",{goal:"A command"},controller)).status,403);
  assert.equal((await get("/delegates",controller)).status,403);
  const open={deviceId:b.deviceId,requestId:randomUUID(),language:"ko"};
  assert.equal((await data(post(endpoint,open,first),403)).code,"DEVICE_SCOPE");
  assert.equal((await post(endpoint,open,{...controller,Origin:"https://unrelated.invalid"})).status,403);
  assert.equal((await post(endpoint,{...open,goal:"Use another executor"},controller)).status,400);
  const ws=new WebSocket(base.replace("http:","ws:")+"/v1/worker/socket",{headers:{...auth(b.access_token),
    "X-Pocket-Direct":"1","X-Pocket-Phone-Control":"1","X-Pocket-Operator":"1"}});
  const frames=on(ws,"message",{signal:AbortSignal.timeout(22000)});
  t.after(()=>ws.terminate());await once(ws,"open");
  async function take(type){const frame=JSON.parse((await frames.next()).value[0]);assert.equal(frame.type,type,frame.code);return frame;}
  function report(commandId,state,seq,extra={}){ws.send(JSON.stringify({type:"REPORT",commandId,state,seq,step:seq,summary:state,...extra}));}
  const prior=await data(post("/v1/commands",{...open,requestId:randomUUID(),goal:"An older task",executor:"worker"},admin),202);
  await take("COMMAND");
  report(prior.commandId,"PENDING_INPUT",1,{pending:{questionId:randomUUID(),prompt:"Continue?"}});await take("ACK");
  assert.ok((await data(post(endpoint,open,controller),202)).closing);
  assert.equal((await take("CANCEL")).commandId,prior.commandId);
  report(prior.commandId,"CANCELLED",2);await take("ACK");
  const job=await data(post(endpoint,open,controller),201), path=endpoint+"/"+job.commandId;
  const command=await take("COMMAND");
  assert.equal(command.directSession,true);assert.equal(command.controlScope,"phone");assert.equal(command.operator,true);assert.equal(command.supportsBodyRetry,true);
  assert.equal((await data(post(endpoint,open,controller))).commandId,job.commandId);
  assert.equal((await data(post(endpoint,{...open,requestId:randomUUID()},controller))).commandId,job.commandId);
  assert.equal((await get(path,first)).status,404);
  ws.send(JSON.stringify({type:"MODEL_CALL",commandId:job.commandId,callId:randomUUID()}));
  assert.equal((await take("ERROR")).code,"DIRECT_NO_MODEL");
  const turnId=randomUUID();
  report(job.commandId,"RUNNING",1,{directTurn:{turnId,inApp:true,currentApp:"Blog",controls:[{id:"r.1",kind:"tap",label:"등록"}],text:[]}});
  await take("ACK");
  const bodyAction={type:"TYPE_BODY",text:"본문 첫 줄\nSecond line"};
  assert.equal((await data(post(path+"/actions",{turnId,action:bodyAction},controller),409)).code,"CONTROL_NOT_OFFERED");
  const act={turnId,action:{type:"CLICK",nodeId:"r.1"}};
  assert.equal((await post(path+"/actions",act,first)).status,404);
  assert.equal((await post(path+"/actions",{...act,turnId:randomUUID()},controller)).status,409);
  const grant=await data(post("/delegates/link",{deviceIds:[b.deviceId],controlScope:"phone",operator:true},admin),201);
  const external=auth(grant.token);
  assert.equal((await get("/delegates",{...admin,...external})).status,403);
  await data(post(path+"/actions",act,controller),202);assert.deepEqual((await take("DIRECT_ACTION")).action,act.action);
  assert.equal((await data(post(endpoint,{...open,requestId:randomUUID()},external),409)).code,"DEVICE_BUSY");
  const bodyTurn=randomUUID(), cursorRequest={turnId:bodyTurn,action:bodyAction};
  report(job.commandId,"RUNNING",2,{directTurn:{turnId:bodyTurn,inApp:true,currentApp:"Blog",controls:[{id:"r.1",kind:"field",label:"제목"}],text:["작성취소"],bodyInput:true}});
  await take("ACK");
  const screen=(await data(get(path,controller))).directTurn;
  assert.equal(screen.bodyInput,true);
  assert.deepEqual(screen.controls.map(c=>c.label),["제목"]);
  assert.equal((await post(path+"/actions",{...cursorRequest,turnId:randomUUID()},controller)).status,409);
  assert.equal((await post(path+"/actions",{...cursorRequest,action:{...bodyAction,nodeId:"r.1"}},controller)).status,400);
  await data(post(path+"/actions",cursorRequest,controller),202);
  assert.deepEqual((await take("DIRECT_ACTION")).action,bodyAction);
  await data(post(path+"/actions",cursorRequest,controller),202);
  const retry={turnId:randomUUID(),inApp:true,currentApp:"Blog",controls:[],text:[],bodyInput:true,pointer:true};
  report(job.commandId,"RUNNING",3,{directTurn:{...retry,retryBodyTurnId:randomUUID()}});
  assert.equal((await take("ERROR")).code,"INVALID_BODY_RETRY");
  report(job.commandId,"RUNNING",3,{directTurn:{...retry,retryBodyTurnId:bodyTurn}});await take("ACK");
  assert.equal((await data(get(path,controller))).directTurn.retryBodyTurnId,bodyTurn);
  const sample="/9j/4AAQ".repeat(20000);
  const point={x:4600,y:5700,previewId:randomUUID()};
  assert.equal((await post(path+"/preview",{turnId:retry.turnId},first)).status,404);
  assert.equal((await post(path+"/preview",{turnId:retry.turnId},external)).status,404);
  assert.equal((await post(path+"/preview",{turnId},controller)).status,409);
  assert.equal((await post(path+"/actions",{turnId:retry.turnId,action:{...bodyAction,...point}},controller)).status,409);
  const pending=post(path+"/preview",{turnId:retry.turnId},controller);
  const ask=await take("PREVIEW_REQUEST");
  assert.equal(ask.turnId,retry.turnId);
  assert.equal((await post(path+"/preview",{turnId:retry.turnId},controller)).status,409);
  const androidFrame=JSON.stringify({commandId:job.commandId,turnId:ask.turnId,requestId:ask.requestId,jpeg:sample,type:"POINTER_FRAME"}).replaceAll("/","\\/");
  assert.ok(androidFrame.length > 161000);
  ws.send(androidFrame);
  const response=await pending;
  assert.equal(response.headers.get("cache-control"),"no-store");
  const preview=await response.json();
  assert.equal(preview.jpeg,sample);assert.equal(preview.previewId,ask.requestId);
  assert.ok(!JSON.stringify(await data(get(path,controller))).includes(sample));
  const action={...bodyAction,...point,previewId:ask.requestId};
  assert.equal((await post(path+"/actions",{turnId:retry.turnId,action:{...action,x:10000}},controller)).status,400);
  const retryAction={turnId:retry.turnId,action};
  await data(post(path+"/actions",retryAction,controller),202);assert.deepEqual((await take("DIRECT_ACTION")).action,action);
  await data(post(path+"/actions",retryAction,controller),202);
  report(job.commandId,"DONE",4,{result:"Registered"});await take("ACK");
  assert.equal((await data(get(path,controller))).result,"Registered");

  const limited=await data(post("/delegates",{duration:"1h",deviceIds:[b.deviceId]},admin),201);
  assert.equal((await get(endpoint,auth(limited.token))).status,403);
  const idle=await data(post(endpoint,{...open,requestId:randomUUID()},controller),201);await take("COMMAND");
  const claim={...open,requestId:randomUUID()};
  assert.ok((await data(post(endpoint,claim,external),202)).closing);
  assert.equal((await take("CANCEL")).commandId,idle.commandId);
  assert.ok((await data(post(endpoint,claim,external),202)).closing);
  report(idle.commandId,"CANCELLED",1);await take("ACK");
  const own=await data(post(endpoint,claim,external),201);
  const direct=await take("COMMAND");assert.equal(direct.directSession,true);
  assert.equal((await get(endpoint+"/"+own.commandId,controller)).status,404);
  report(own.commandId,"PENDING_APPROVAL",1,{pending:{approvalId:randomUUID(),observationId:randomUUID(),actionDigest:"a".repeat(64),summary:"Protected",button_label:"송금"}});
  assert.equal((await take("ACK")).state,"CANCELLED");await take("CANCEL");
  const stopped=await data(get(endpoint+"/"+own.commandId,external));
  assert.equal(stopped.state,"CANCELLED");assert.equal(stopped.pendingApproval,undefined);
  await frames.return();
});

test("cursor input requires a current in-app phone operator turn", async ()=>{
  const {readTurn}=await import("../src/direct-control.js");
  const now=Date.now(), view={turnId:randomUUID(),inApp:true,currentApp:"Notes",controls:[],text:[],bodyInput:true};
  assert.equal(readTurn(view,now,now+60000,true,true).bodyInput,true);
  assert.throws(()=>readTurn(view,now,now+60000,true,false));
  assert.throws(()=>readTurn({...view,inApp:false,currentApp:undefined},now,now+60000,true,true));
  assert.throws(()=>readTurn(view,now,now+60000,false,false));
});
