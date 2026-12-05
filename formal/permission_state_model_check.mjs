// Bounded state-machine refinement of the actual Android host reference.
// Does not claim Kotlin, JNI, Android OS or emulator execution.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {PermissionReference} from '../lib/permission_reference.mjs';
const source=readFileSync(new URL('../lib/permission_reference.mjs',import.meta.url),'utf8');
const refreshes=Array.from({length:8},(_,n)=>[
  Boolean(n&4),Boolean(n&2),Boolean(n&1)
]);
const actions=[...refreshes.map(bits=>({kind:'refresh',bits})),{kind:'close'}];
const key=s=>JSON.stringify(s);
const initial=()=>({alive:true,bits:[false,false,false]});
function update(s,action) {
  if(action.kind==='close')return {
    state:{alive:false,bits:[false,false,false]},closedNow:s.alive
  };
  return {state:{alive:s.alive,bits:action.bits},closedNow:null};
}
function probe(x,s,trace) {
  const allowed=s.alive&&s.bits.every(Boolean);
  for(const [scene,actor,generation,expected] of [
    [5,7,11,allowed],[4,7,11,false],[5,6,11,false],
    [5,7,10,false],[5,7,12,false],
    [0,7,11,false],[5,0,11,false]
  ]) assert.equal(x.canUse(scene,actor,generation),expected,
    'permission mismatch '+trace);
}
function verifySequence(Ctor,seq) {
  const x=new Ctor(5,7,11);
  let s=initial();
  probe(x,s,'initial');
  for(const action of seq) {
    const next=update(s,action);
    if(action.kind==='close')assert.equal(x.close(),next.closedNow,
      'close mismatch');
    else x.refresh(...action.bits);
    s=next.state;
    probe(x,s,JSON.stringify(seq));
  }
  // A close is irreversible: notifications must not restore grant authority.
  x.close();x.refresh(true,true,true);
  assert.equal(x.canUse(5,7,11),false,'terminal close mismatch');
  assert.equal(x.close(),false,'non-idempotent close');
  // Bad host refresh arguments must fail without executing guest code.
  assert.throws(()=>x.refresh(1,true,true),TypeError);
}
function exhaustive(Ctor,bound=3) {
  let checked=0;
  const run=seq=>{
    verifySequence(Ctor,seq);checked++;
    if(seq.length===bound)return;
    for(const action of actions)run([...seq,action]);
  };
  run([]);
  return checked;
}
const sequences=exhaustive(PermissionReference,4);
assert.equal(sequences,1+9+81+729+6561);
async function killMutation(original,changed,name) {
  assert.equal(source.split(original).length,2,
    'expected exactly one production guard '+name);
  const code=source.replace(original,changed);
  const url='data:text/javascript;base64,'+Buffer.from(code).toString('base64');
  const {PermissionReference:Candidate}=await import(url);
  let killed=false;
  try {exhaustive(Candidate,2);}
  catch(e) {
    if(e instanceof assert.AssertionError &&
       /mismatch/.test(e.message))killed=true;
    else throw e; // A broken import or test harness is not mutation evidence.
  }
  assert.ok(killed,'surviving production mutation '+name);
}
await killMutation('this.#alive && scene===this.#scene',
  'true && scene===this.#scene','alive-fence-removed');
await killMutation('this.#os && this.#entitled && this.#granted',
  'this.#os && true && this.#granted','entitlement-check-removed');
console.log(JSON.stringify({classification:'ANDROID_HOST_REFERENCE',
  boundedSequences:sequences,mutantsKilled:2,
  kotlinBridge:'NOT_EXECUTED_BY_MODEL',androidDevice:'NOT_EXECUTED'}));
