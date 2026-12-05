import { directControls } from "./direct-controls.js";
const el=id=>document.getElementById(id);
const end=new Set(["DONE","FAILED","CANCELLED","EXPIRED","OUTCOME_UNKNOWN"]);
let token="", devices=[], jobs=[], selected="", current, sending=false, draft=null, retryAfter=0;
let directApp=null;
let authenticated=false;
const renderDirect=directControls((jobId,turnId,action)=>run(async()=>{
  if(current?.commandId!==jobId || current?.directTurn?.turnId!==turnId)return;
  try { await api("/jobs/"+jobId+"/actions",{turnId,action}); }
  catch(e){if(e.code==="REFRESH_DIRECT_SCREEN" || e.code==="TURN_ALREADY_USED"){await refresh();return;}throw e;}
  delete current.directTurn;draw();
  await new Promise(resolve=>setTimeout(resolve,850));
  await refresh();
}),()=>serverNow());
function draw(){
  const device=devices.find(d=>d.deviceId===selected);
  renderDirect(current,directApp,sending);
  el("device-state").textContent=(device?.connection||"offline").toUpperCase();
  const job=current, raw=job?.state, state=!raw?"IDLE":raw==="CANCELLED"?"CANCELED":["FAILED","EXPIRED","OUTCOME_UNKNOWN"].includes(raw)?"FAILED":
    ["PENDING_APPROVAL","DONE"].includes(raw)?raw:"RUNNING";
  el("job-id").textContent=job?.commandId||"—";el("job-state").textContent=state;
  el("progress").textContent=(job?.step||0)+" / 20 · "+Math.floor((job?.elapsed_ms||0)/1000)+"s";
  el("action").textContent=job?.display_status||"—";el("result").textContent=job?.result||"—";
  const human=el("human");human.hidden=true;human.textContent="";
  if(raw==="PENDING_APPROVAL"){
    const p=job.pendingApproval;
    const remaining=Math.max(0,Math.ceil((Date.parse(p.expiresAt)-serverNow())/1000));
    human.textContent="HUMAN_APPROVAL_REQUIRED: Sensitive action detected (button: "+(p.button_label||"screen action")+"). External AI agents cannot approve this action. Ask the owner to compare this button with their goal on their personal controller. They can approve within 180 seconds or cancel. Pause until they decide, then click Refresh Job Status. Remaining at last refresh: "+remaining+"s.";
    human.hidden=false;
  }else if(["PENDING_INPUT","REAUTH_REQUIRED","DEVICE_LOCKED"].includes(raw)){
    human.textContent="HUMAN_INPUT_REQUIRED: "+raw+". Ask the owner to check their controller or Android worker, then refresh.";human.hidden=false;
  }
  el("history").replaceChildren(...(job?.history||[]).map(h=>{const li=document.createElement("li");li.textContent=h.step+" / 20 · "+h.display_status;return li;}));
  el("device").disabled=sending||!token||!devices.length;el("goal").disabled=sending||!token;
  el("refresh").disabled=sending||!token;
  el("run").disabled=sending||!token||!device||device.connection==="offline"||jobs.some(j=>!end.has(j.state));
  el("cancel").disabled=sending||!job||end.has(raw)||raw==="CANCEL_REQUESTED";
  el("key").disabled=sending;el("auth").querySelector("button").disabled=sending;
  el("auth").hidden=authenticated;el("disconnect").hidden=!authenticated;el("disconnect").disabled=sending;
}
let offset=0;
const serverNow=()=>Date.now()+offset;
function clear(){token="";authenticated=false;directApp=null;jobs=[];devices=[];selected="";current=null;draft=null;el("device").replaceChildren();draw();}
function select(){current=jobs.find(j=>j.deviceId===selected);draw();}
async function api(path,body){
  if(Date.now()<retryAfter)throw Error("Rate limit. Wait before refreshing.");
  const res=await fetch(path,{method:body===undefined?"GET":"POST",credentials:"omit",cache:"no-store",referrerPolicy:"no-referrer",
    headers:{Authorization:"Bearer "+token,...(body===undefined?{}:{"Content-Type":"application/json"})},body:body===undefined?undefined:JSON.stringify(body)});
  const data=await res.json();
  if(res.status===401){clear();throw Error("Token expired or revoked. Ask the owner for a new kit.");}
  if(res.status===429)retryAfter=Date.now()+1000*(Number(res.headers.get("Retry-After"))||10);
  if(!res.ok){
    const messages={UPDATE_WORKER_FOR_DIRECT_CONTROL:"Update Pocket Worker on the spare phone to beta 9 or later, then restart its worker session.",DIRECT_WORKER_UNAVAILABLE:"Reconnect the spare phone, then refresh.",DEVICE_BUSY:"The phone already has a job. Ask the owner to finish or cancel it before starting another."};
    throw Object.assign(Error(messages[data.code]||data.code||"HTTP "+res.status),{code:data.code});
  }
  return data;
}
async function refresh(){
  const d=await api("/status");devices=d.devices;jobs=d.jobs;directApp=d.directApp||null;offset=Date.parse(d.server_time)-Date.now();
  el("device").replaceChildren(...devices.map(item=>new Option(item.displayName,item.deviceId)));
  if(!devices.some(d=>d.deviceId===selected))selected=devices[0]?.deviceId||"";
  el("device").value=selected;select();
}
async function run(fn){
  if(sending)return;sending=true;el("notice").textContent="";draw();
  try{await fn();}catch(e){el("notice").textContent=e.message;}finally{sending=false;draw();}
}
el("key").addEventListener("input",()=>{retryAfter=0;clear();});
async function connect(){
  clear();
  const value=el("key").value.trim();
  if(!value.startsWith("pwd1."))throw Error("Enter a delegate token from your controller.");
  token=value;
  try{await refresh();authenticated=true;el("key").value="";}
  catch(error){clear();throw error;}
}
el("auth").onsubmit=e=>{e.preventDefault();run(connect);};
function disconnect(){
  el("goal").value="";el("key").value="";el("notice").textContent="";retryAfter=0;clear();
}
el("disconnect").onclick=disconnect;
el("device").onchange=()=>{selected=el("device").value;select();};
el("refresh").onclick=()=>run(refresh);
el("submit-job").onsubmit=e=>{e.preventDefault();if(el("run").disabled)return;run(async()=>{
  const goal=el("goal").value.trim();if(!goal)return;
  if(!draft||draft.goal!==goal||draft.deviceId!==selected)draft={requestId:crypto.randomUUID(),deviceId:selected,goal,language:/[가-힣]/.test(goal)?"ko":"en"};
  await api("/jobs",draft);draft=null;el("goal").value="";await refresh();
});};
el("cancel").onclick=()=>run(async()=>{if(current){await api("/jobs/"+current.commandId+"/cancel",{});await refresh();}});
function openInvite(){
  const fragment=new URLSearchParams(location.hash.slice(1));
  const key=fragment.get("delegate_token");
  if(key && sending){location.reload();return;}
  if(location.hash)history.replaceState(null,"",location.pathname);
  if(!key){draw();return;}
  disconnect();
  el("key").value=key;
  if(fragment.get("connect")==="1")run(connect);
}
window.addEventListener("hashchange",openInvite);
openInvite();
