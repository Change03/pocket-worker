export function directControls(send,serverNow) {
  const panel=document.getElementById("direct"), controls=document.getElementById("screen-controls");
  let rendered=null;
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
  return function render(job,app,busy) {
    panel.hidden=!app;document.getElementById("shared-app").textContent=app||"";
    const turn=job?.state==="RUNNING" && job.directTurn && Date.parse(job.directTurn.expiresAt)>serverNow()?job.directTurn:null;
    let hint="Run a task to see the available controls.";
    if(turn)hint=turn.inApp?"CURRENT_SCREEN · Shared app is open":"CURRENT_SCREEN · Shared app is in the background";
    else if(job?.pendingApproval?.approvalId || job?.pendingQuestion?.questionId)hint="Respond to the current request above.";
    else if(job?.state==="PENDING_APPROVAL")hint="Owner approval pending.";
    else if(job && !["DONE","FAILED","CANCELLED","EXPIRED","OUTCOME_UNKNOWN"].includes(job.state))hint="Waiting for the worker. Refresh Job Status for the next screen.";
    document.getElementById("screen-state").textContent=hint;
    if (rendered!==(turn?.turnId||null)) {
      controls.replaceChildren();rendered=turn?.turnId||null;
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
            const box=group("Tap on phone");
            for(const c of taps) {
              const label=taps.filter(other=>other.label===c.label).length>1 ? c.label+" ("+c.id+")" : c.label;
              button(label,()=>act({type:"CLICK",nodeId:c.id}),box).dataset.nodeId=c.id;
            }
          }
          for(const c of turn.controls.filter(c=>c.kind==="field")){
            const box=group("Enter text on phone"),input=entry(c.label,box,2000);
            button("Type in "+c.label,()=>{if(input.value.trim())act({type:"TYPE",nodeId:c.id,text:input.value});},box);
          }
          const nav=group("Navigate");
          for(const dir of ["UP","DOWN","LEFT","RIGHT"])button("Scroll "+dir.toLowerCase(),()=>act({type:"SCROLL",dir}),nav);
          button("Go back",()=>act({type:"BACK"}),nav);
        }else button("Open shared app",()=>act({type:"OPEN"}));
        button("Read phone screen again",()=>act({type:"REFRESH"}));
        const finish=group("Finish task"),result=entry("Verified result",finish,500);
        button("Finish task",()=>{if(result.value.trim())act({type:"DONE",result:result.value.trim()});},finish);
      }
    }
    for(const element of controls.querySelectorAll("button, textarea"))element.disabled=busy;
  };
}
