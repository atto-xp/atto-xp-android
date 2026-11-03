import test from 'node:test';
import assert from 'node:assert/strict';
import {PermissionReference} from '../lib/permission_reference.mjs';
test('three independent authority checks fail closed',()=>{
 const x=new PermissionReference(1,2,3);
 assert.equal(x.canUse(1,2,3),false);
 x.refresh(true,true,true); assert.equal(x.canUse(1,2,3),true);
 for(const bits of [[false,true,true],[true,false,true],[true,true,false]]){
   x.refresh(...bits);assert.equal(x.canUse(1,2,3),false);
 }
});
test('revoke after admission but before dispatch denies',()=>{
 const x=new PermissionReference(1,2,3);
 x.refresh(true,true,true);assert.equal(x.canUse(1,2,3),true);
 x.refresh(false,true,true);assert.equal(x.canUse(1,2,3),false);
});
test('cross-actor, cross-scene, stale generation and close deny',()=>{
 const x=new PermissionReference(1,2,3);x.refresh(true,true,true);
 assert.equal(x.canUse(2,2,3),false);
 assert.equal(x.canUse(1,3,3),false);
 assert.equal(x.canUse(1,2,4),false);
 assert.throws(()=>x.refresh('true',true,true));
 assert.equal(x.close(),true);assert.equal(x.close(),false);
 x.refresh(true,true,true);assert.equal(x.canUse(1,2,3),false);
});
