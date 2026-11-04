/* Android HOST model, not Kotlin, JNI, device or emulator evidence. */
export class PermissionReference {
 #scene; #actor; #generation; #alive=true;
 #os=false; #entitled=false; #granted=false;
 constructor(scene,actor,generation){
   if(![scene,actor,generation].every(x=>Number.isSafeInteger(x)&&x>0))
     throw new TypeError('invalid host identities');
   this.#scene=scene;this.#actor=actor;this.#generation=generation;
 }
 /* Trusted OS notifications only; not guest-callable API. */
 refresh(os,entitled,granted){
   if(![os,entitled,granted].every(x=>typeof x==='boolean'))
     throw new TypeError('invalid permission state');
   this.#os=os;this.#entitled=entitled;this.#granted=granted;
 }
 canUse(scene,actor,generation){
   return this.#alive && scene===this.#scene && actor===this.#actor &&
     generation===this.#generation && this.#os && this.#entitled && this.#granted;
 }
 close(){
   if(!this.#alive) return false;
   this.#alive=false;this.#os=false;this.#entitled=false;this.#granted=false;
   return true;
 }
}
