// Screen-space line clipping: a fast swipe selects every bay crossed by the
// actual finger path, even when the browser coalesces or drops move events.
export function crossesRect(a,b,r){
 const dx=b.x-a.x,dy=b.y-a.y;
 let lo=0,hi=1;
 for(const [p,q] of [[-dx,a.x-r.left],[dx,r.right-a.x],[-dy,a.y-r.top],[dy,r.bottom-a.y]]){
  if(p===0){if(q<0)return false;continue;}
  const t=q/p;
  if(p<0)lo=Math.max(lo,t);else hi=Math.min(hi,t);
  if(lo>hi)return false;
 }
 return true;
}
export function crossedBays(bays,zone,a,b){
 return bays.filter(v=>v.id.startsWith(zone)&&crossesRect(a,b,v.rect)).map(v=>v.id);
}
// Apply the chosen absolute state once, preserving unavailable bays during a
// normal swipe. Unblocking in unavailable mode must not clear parked vehicles.
export function applyDrag(current,selected,value,blockMode){
 const next={...(current||{})},changes=[];
 for(const id of new Set(selected)){
  const old=next[id]||0;
  if(!blockMode&&old===2)continue;
  if(blockMode&&value===0&&old!==2)continue;
  if(old!==value){next[id]=value;changes.push([id,old,value]);}
 }
 return {next,changes};
}
