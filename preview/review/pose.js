/* Core-backed preview adapter. Composition, overlays and skinning live in pose/ only. */
(function(root){
const request=typeof module!=='undefined'?require('../../scripts/pose_client.cjs').request:value=>{
 const xhr=new XMLHttpRequest();xhr.open('POST','/pose',false);xhr.setRequestHeader('Content-Type','application/json');xhr.send(JSON.stringify(value));
 const result=JSON.parse(xhr.responseText);if(result.error)throw Error(result.error);return result;
};
function spliceFit(model,fit){if(!fit)return model;const result=request({op:'register',model,fit});request({op:'release',id:result.id});return result.model;}
class RuntimePose{
 constructor(model,scale=1,revision=null,fit=null){
  const result=request({op:'register',model,revision,fit});this.id=result.id;this.model=result.model;this.scale=scale;
  this.clips={...this.model.clips,...this.model.behavior_clips};this.rootBone=this.model.bones.findIndex(b=>b.name==='root');this.expression('neutral');
 }
 expressionSpan(action,t){
  const clip=this.clips[action];t=clip.loop?t%clip.duration:Math.max(0,Math.min(t,clip.duration));
  return (clip.expression_spans||[]).find(s=>t>=s[0]&&(t<s[1]||(!clip.loop&&t>=clip.duration&&s[1]>=clip.duration)));
 }
 expressionFor(action,t,fallback='neutral'){
  return this.expressionSpan(action,t)?.[2]||fallback;
 }
 expression(name){this.selectedExpression=name;}
 dispose(){request({op:'release',id:this.id});}
 frame(action,t,adjustment=null,intensity=null){
  const result=request({op:'render',id:this.id,action,time:t,adjustment,intensity,expression:this.selectedExpression,scale:this.scale,...(this.approach?{approach:this.approach}:{}),...(this.size!=null?{size:this.size}:{}),...(this.retention?{retention:this.retention}:{}),...(this.wall?{wall:this.wall}:{}),...(this.bow?{bow:this.bow}:{}),...(this.beside?{beside:this.beside,yaw:this.yaw||0,...(this.step?{step:this.step}:{})}:{}),...(this.paperCover?{paperCover:this.paperCover}:{}),...(this.leashLoop?{leashLoop:this.leashLoop}:{}),...(this.iceShell?{iceShell:this.iceShell}:{}),...(this.raincoat?{raincoat:this.raincoat}:{}),...(this.wornHat?{hat:this.wornHat}:{}),...(this.heldProp?{held:this.heldProp}:{}),...(this.motion?{motion:this.motion}:{}),...(this.clock!=null?{clock:this.clock}:{}),...(this.blend?{blend:this.blend}:{}),...(this.belly?{belly:this.belly}:{}),...(this.birth?{birth:this.birth}:{})});
  this.output=Float64Array.from(result.vertices);this.world=result.world;this.rootPose=result.root_pose;this.bowReach=result.bow_reach;this.bowAhead=result.bow_ahead;this.bowMouth=result.bow_mouth;this.paperTop=result.paper_top||null;this.paperUnder=result.paper_under||null;this.leashMesh=result.leash_loop||null;this.iceShellMesh=result.ice_shell||null;this.raincoatMesh=result.raincoat||null;this.raincoatFit=result.raincoat_fit||null;this.hatRows=result.hat||null;this.heldRows=result.held||null;this.skin=result.skin||null;this.birthChild=result.birth_child||null;this.birthMark=result.birth_mark||null;this.bellyPaint=result.belly_paint||null;return this.output;
 }
 rootPoint(point){const m=this.world[this.rootBone];return [0,1,2].map(r=>m[r*4]*point[0]+m[r*4+1]*point[1]+m[r*4+2]*point[2]+m[r*4+3]);}
}
root.RuntimePose=RuntimePose;root.spliceFit=spliceFit;if(typeof module!=='undefined')module.exports={RuntimePose,spliceFit};
})(typeof window==='undefined'?globalThis:window);
