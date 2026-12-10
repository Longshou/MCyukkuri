/* Worker thread bridging Node pose clients to pose_check.py --serve (restarts once on crash). */
'use strict';
const {workerData}=require('worker_threads'),{spawn}=require('child_process'),path=require('path'),readline=require('readline');
const python=process.env.POSE_PYTHON||(process.platform==='win32'?'C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe':'python3');
let server=null,stderrTail=[],pending=null,restarted=false;
function reply(result){pending=null;restarted=false;workerData.port.postMessage(result);Atomics.store(workerData.signal,0,1);Atomics.notify(workerData.signal,0);}
function alive(){return server&&server.exitCode===null&&server.signalCode===null&&server.stdin&&!server.stdin.destroyed;}
function start(){
  stderrTail=[];
  const child=spawn(python,[path.join(__dirname,'pose_check.py'),'--serve'],{env:{...process.env,PYTHONUTF8:'1'},stdio:['pipe','pipe','pipe']});
  server=child;
  readline.createInterface({input:child.stderr}).on('line',line=>{stderrTail.push(line);if(stderrTail.length>40)stderrTail.shift();});
  readline.createInterface({input:child.stdout}).on('line',line=>{if(child===server&&pending!==null)reply(JSON.parse(line));});
  const onFail=reason=>{
    if(child!==server)return;
    server=null;
    if(pending===null)return;
    if(!restarted){restarted=true;send(pending);return;}
    const tail=stderrTail.join('\n');
    reply({error:'Pose server failed after restart ('+reason+')'+(tail?':\n'+tail:'')});
  };
  child.on('error',e=>onFail(e.message));
  child.on('close',(code,sig)=>onFail('exit='+(code??sig)));
  child.stdin.on('error',e=>onFail(e.message));
}
function send(payload){
  if(!alive()){
    if(server){try{server.kill();}catch{}}
    start();
  }
  try{server.stdin.write(payload);}catch(e){
    const cur=server;server=null;try{if(cur)cur.kill();}catch{}
    if(!restarted){restarted=true;send(payload);return;}
    const tail=stderrTail.join('\n');
    reply({error:'Pose server failed after restart ('+e.message+')'+(tail?':\n'+tail:'')});
  }
}
start();
workerData.port.on('message',value=>{
  const payload=JSON.stringify(value)+'\n';
  pending=payload;restarted=false;
  if(!alive()){restarted=true;}
  send(payload);
});
process.on('exit',()=>{if(server)try{server.kill();}catch{}});
