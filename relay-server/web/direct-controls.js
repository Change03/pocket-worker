export function directControls(send,serverNow) {
  const panel=document.getElementById("direct"), controls=document.getElementById("screen-controls");
  let rendered=null, pendingBody=null;
  const text=(en,ko)=>document.documentElement.lang==="ko"?ko:en;
  function button(label,fn,container=controls) {
    const b=document.createElement("button");b.type="button";b.textContent=label;b.onclick=fn;container.append(b);return b;
  }
  function group(name) {
    const box=document.createElement("fieldset"),label=document.createElement("legend");label.textContent=name;
    box.append(label);controls.append(box);return box;
  }
  function entry(label,parent,max) {
    const text=document.createElement("label"),input=document.createElement("textarea");
    text.textContent=label;input.maxLength=max;input.rows=2;text.append(input);parent.append(text);return input;
  }
  return function render(job,app,busy,phone) {
    panel.hidden=!app && !phone;document.getElementById("shared-app").textContent=phone?text("Spare phone","공기계"):app||"";
    const turn=job?.state==="RUNNING" && job.directTurn && Date.parse(job.directTurn.expiresAt)>serverNow()?job.directTurn:null;
    if (pendingBody && (job?.commandId!==pendingBody.job || job.state!=="RUNNING" ||
      turn && turn.turnId!==pendingBody.turn && turn.retryBodyTurnId!==pendingBody.turn)) pendingBody=null;
    let hint=text("Open direct control to see the phone screen.","직접 제어를 열면 공기계 화면이 표시돼요.");
    if(turn)hint="CURRENT_SCREEN · "+(turn.inApp ? turn.currentApp||app : text("Choose an app to open","열 앱을 선택하세요"));
    else if(job)hint=job.display_status||text("Reading the phone screen…","공기계 화면을 읽고 있어요.");
    if(job?.state==="DEVICE_LOCKED") hint+=" "+text("Wake and unlock the spare phone, then refresh its status.", "공기계 화면을 켜고 잠금을 해제한 뒤 상태를 새로고침하세요.");
    document.getElementById("screen-state").textContent=hint;
    const key=turn?turn.turnId+document.documentElement.lang:null;
    if (rendered!==key) {
      controls.replaceChildren();rendered=key;
      if (turn) {
        const act=action=>send(job.commandId,turn.turnId,action);
        if(turn.inApp) {
          if(turn.text.length) {
            const lines=document.createElement("ul");
            for(const line of turn.text){const item=document.createElement("li");item.textContent=line;lines.append(item);}
            controls.append(lines);
          }
          const taps=turn.controls.filter(c=>c.kind==="tap");
          if(taps.length) {
            const box=group(text("Tap on phone","누를 항목"));
            for(const c of taps) {
              const label=taps.filter(other=>other.label===c.label).length>1 ? c.label+" ("+c.id+")" : c.label;
              button(label,()=>act({type:"CLICK",nodeId:c.id}),box).dataset.nodeId=c.id;
            }
          }
          for(const c of turn.controls.filter(c=>c.kind==="field")){
            const box=group(text("Enter text on phone","텍스트 입력")),input=entry(c.label,box,2000);
            button(text("Type in "+c.label,c.label+" 입력"),()=>{if(input.value.trim())act({type:"TYPE",nodeId:c.id,text:input.value});},box);
          }
          if(turn.bodyInput) {
            const box=group(text("Enter text on phone","텍스트 입력"));
            const input=entry(text("Post body","본문"),box,2000);
            input.rows=4;
            if(pendingBody && turn.retryBodyTurnId===pendingBody.turn) input.value=pendingBody.text;
            const hint=document.createElement("p");
            hint.textContent=turn.retryBodyTurnId && job.display_status ? job.display_status : text("Pocket Worker focuses the body and types at its cursor.","공기계가 본문에 커서를 놓고 그 위치에 입력해요.");
            box.append(hint);
            button(text("Type in post body","본문 입력"),()=>{
              if(!input.value.trim())return;
              pendingBody={job:job.commandId,turn:turn.turnId,text:input.value};
              act({type:"TYPE_BODY",text:input.value});
            },box);
          }
          const nav=group(text("Navigate","화면 이동"));
          for(const dir of ["UP","DOWN","LEFT","RIGHT"])button(text("Scroll "+dir.toLowerCase(),({UP:"위",DOWN:"아래",LEFT:"왼쪽",RIGHT:"오른쪽"})[dir]+"로 스크롤"),()=>act({type:"SCROLL",dir}),nav);
          button(text("Go back","뒤로"),()=>act({type:"BACK"}),nav);
          if(phone)button(text("Go Home","홈 화면"),()=>act({type:"HOME"}),nav);
        }else if(!phone) button(text("Open shared app","공유된 앱 열기"),()=>act({type:"OPEN"}));
        if(phone){
          const box=group(text("Open another app","다른 앱 열기"));
          for(const name of turn.apps||[])button(name,()=>act({type:"OPEN_APP",name}),box);
          const input=entry(text("Installed app name","설치된 앱 이름"),box,80);
          button(text("Open app","앱 열기"),()=>{if(input.value.trim())act({type:"OPEN_APP",name:input.value.trim()});},box);
        }
        button(text("Read phone screen again","현재 화면 다시 읽기"),()=>act({type:"REFRESH"}));
        button(text("Finish direct control","직접 제어 완료"),()=>act({type:"DONE",result:text("Direct control finished.","직접 제어를 마쳤어요.")}));
      }
    }
    for(const element of controls.querySelectorAll("button, textarea"))element.disabled=busy;
  };
}
