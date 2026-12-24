/* Static rear-care reach audit through the pure pose CLI; no game. */
const fs=require('fs'),path=require('path');
const root=path.resolve(__dirname,'../../../..'),assets=path.join(root,'src/main/resources/assets/mcyukkuri');
const read=p=>JSON.parse(fs.readFileSync(path.join(assets,p),'utf8'));
const {RuntimePose}=require(path.join(root,'preview/review/pose.js'));
const cfg=read('yukkuri_presentation/toilet_contact.json'),fits=read('yukkuri_presentation/placement_fit.json').models;
const anchors={...read('yukkuri_presentation/living.json').variants,...read('yukkuri_presentation/subspecies.json')};
const bodies=read('yukkuri_presentation/body_geometry.json').variants;
const width=id=>(bodies[id].bounds[0][1]-bodies[id].bounds[0][0])/16;
const results=[],cases=Object.keys(cfg.models).map(id=>({id,child:id}));
cases.push({id:'reimu',child:'reimu_bean'},{id:'marisa',child:'marisa_bean'});
for(const {id,child} of cases){
 const revision=cfg.models[id];
 const pose=new RuntimePose(read(`yukkuri/${id}.json`),1,revision,fits[id]),anchor=anchors[id].mouth;
 const form=id.includes('deibu')?1.5:1,childForm=child.includes('deibu')?1.5:1;
 const pw=width(id)*form,small=.2*childForm,cw=width(child)*small;
 // A tall body stands off as far as its bow brings its face ahead (FamilyFeedingContact.overhang), and bows to the rear instead of leaning.
 let hang=0;const tall=anchor[1]>bodies[id].height/2;
 if(tall){pose.bow={anchor,toward:'PARTNER',y:anchors[child].mouth[1]*small/form,under:bodies[child].height*small/form};pose.frame('idle',0);
  hang=Math.max(0,(pose.bowAhead*form-bodies[child].bounds[2][0]*small)/16-(pw+cw)*.5);}
 const distance=(pw+cw)*.5+hang+.05,target=[0,.04*16/form,(-distance+cw*.55)*16/form];let maximum=0;
 if(tall)pose.bow={anchor,toward:'PARTNER',y:target[1]};
 for(let tick=0;tick<10;tick+=.5){
  const time=tick/20;if(tall)pose.frame('first_toilet_assist',time);else pose.careFrame('first_toilet_assist',time,anchor,target);const mouth=tall?pose.bowMouth:pose.rootPoint(anchor);
  maximum=Math.max(maximum,Math.hypot(...target.map((v,i)=>v-mouth[i]))/16);
 }
 results.push({id,child,adultScale:form,childScale:.2*childForm,standingDistance:distance,maxTongueLength:maximum,reachable:maximum<=cfg.tongue.max_reach});
 pose.dispose();
}
const output=path.join(root,'.local/reports/toilet-contact-reach.json');fs.mkdirSync(path.dirname(output),{recursive:true});fs.writeFileSync(output,JSON.stringify({note:'Offline same-form adults/0.2 children plus ordinary parents with bean-form children at nominal standing distance; tall adults bow. No collision/AI simulation.',limit:cfg.tongue.max_reach,results},null,2)+'\n');
for(const r of results)console.log(`${r.id} -> ${r.child}: ${r.maxTongueLength.toFixed(4)} / ${cfg.tongue.max_reach} ${r.reachable?'PASS':'UNREACHABLE'}`);
if(results.some(r=>!r.reachable))process.exitCode=1;
