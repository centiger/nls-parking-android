// Only current, heartbeat-confirmed installations count as receivers.
// Old releases and abandoned records have no trustworthy lastSeen timestamp.
export const PRESENCE_TTL=60000;
export function currentPresence(records, now, selfKey, selfSession){
 const byDevice=new Map();
 let unverified=0,expired=0;
 for(const [session,v] of Object.entries(records||{})){
  if(!v||typeof v!=='object'||typeof v.deviceKey!=='string'||!v.deviceKey||typeof v.lastSeen!=='number'||!Number.isFinite(v.lastSeen)||typeof v.name!=='string'||!v.name.trim()){
   unverified++;continue;
  }
  if(v.lastSeen<now-PRESENCE_TTL||v.lastSeen>now+10000){expired++;continue;}
  const candidate={session,deviceKey:v.deviceKey,lastSeen:v.lastSeen,name:v.name.trim(),self:v.deviceKey===selfKey||session===selfSession};
  const old=byDevice.get(v.deviceKey);
  // A parallel or recently closed session of the same installation is one device.
  // Prefer this page's session for the current device, otherwise the freshest row.
  if(!old||candidate.session===selfSession||(old.session!==selfSession&&candidate.lastSeen>old.lastSeen))byDevice.set(v.deviceKey,candidate);
 }
 const confirmed=[...byDevice.values()].sort((a,b)=>Number(b.self)-Number(a.self)||a.name.localeCompare(b.name,'ko')||a.deviceKey.localeCompare(b.deviceKey));
 return {confirmed,unverified,expired};
}
