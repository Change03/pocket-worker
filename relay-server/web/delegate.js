const el=id=>document.getElementById(id);
const secret=new URLSearchParams(location.hash.slice(1)).get("delegate_token");
if(location.hash)history.replaceState(null,"",location.pathname);
if(secret)el("key").value=secret;
const end=new Set(["DONE","FAILED","CANCELLED","EXPIRED","OUTCOME_UNKNOWN"]);
let token="", devices=[], jobs=[], selected="", current, sending=false, draft=null, retryAfter=0;
function draw(){
  const device=devices.find(d=>d.deviceId===selected);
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
    human.textContent="HUMAN_APPROVAL_REQUIRED: Sensitive action detected (button: "+(p.button_label||"screen action")+"). External AI agents cannot approve this action. Pause and ask the user to open their personal phone controller and approve within 180 seconds, then click Refresh Job Status. Remaining at last refresh: "+remaining+"s.";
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
}
let offset=0;
const serverNow=()=>Date.now()+offset;
function clear(){token="";jobs=[];devices=[];selected="";current=null;draft=null;el("device").replaceChildren();draw();}
function select(){current=jobs.find(j=>j.deviceId===selected);draw();}
async function api(path,body){
  if(Date.now()<retryAfter)throw Error("Rate limit. Wait before refreshing.");
  const res=await fetch(path,{method:body===undefined?"GET":"POST",credentials:"omit",cache:"no-store",referrerPolicy:"no-referrer",
    headers:{Authorization:"Bearer "+token,...(body===undefined?{}:{"Content-Type":"application/json"})},body:body===undefined?undefined:JSON.stringify(body)});
  const data=await res.json();
  if(res.status===401){clear();throw Error("Token expired or revoked. Ask the owner for a new kit.");}
  if(res.status===429)retryAfter=Date.now()+1000*(Number(res.headers.get("Retry-After"))||10);
  if(!res.ok)throw Error(data.code||"HTTP "+res.status);
  return data;
}
async function refresh(){
  const d=await api("/status");devices=d.devices;jobs=d.jobs;offset=Date.parse(d.server_time)-Date.now();
  el("device").replaceChildren(...devices.map(item=>new Option(item.displayName,item.deviceId)));
  if(!devices.some(d=>d.deviceId===selected))selected=devices[0]?.deviceId||"";
  el("device").value=selected;select();
}
async function run(fn){
  if(sending)return;sending=true;el("notice").textContent="";draw();
  try{await fn();}catch(e){el("notice").textContent=e.message;}finally{sending=false;draw();}
}
el("key").addEventListener("input",()=>{retryAfter=0;clear();});
el("auth").onsubmit=e=>{e.preventDefault();run(async()=>{clear();token=el("key").value.trim();if(!token.startsWith("pwd1.")){clear();throw Error("Enter a delegate token from your controller.");}await refresh();});};
el("device").onchange=()=>{selected=el("device").value;select();};
el("refresh").onclick=()=>run(refresh);
el("submit-job").onsubmit=e=>{e.preventDefault();if(el("run").disabled)return;run(async()=>{
  const goal=el("goal").value.trim();if(!goal)return;
  if(!draft||draft.goal!==goal||draft.deviceId!==selected)draft={requestId:crypto.randomUUID(),deviceId:selected,goal,language:/[가-힣]/.test(goal)?"ko":"en"};
  await api("/jobs",draft);draft=null;el("goal").value="";await refresh();
});};
el("cancel").onclick=()=>run(async()=>{if(current){await api("/jobs/"+current.commandId+"/cancel",{});await refresh();}});
draw();
