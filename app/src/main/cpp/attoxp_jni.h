#ifndef ATTOXP_JNI_H
#define ATTOXP_JNI_H
/* What attoxp_jni.c and attoxp_jni_process.c share. */
#include <jni.h>
#include "attoxp_app.h"
#include "attoxp_smoke.h"

#define KOTLIN_FN(name) Java_org_attoxp_android_AttoXPNative_##name

/* Logs and clears an exception of the last call. */
int jni_threw(JNIEnv *env);
jbyteArray jni_bytes(JNIEnv *env, const char *text);
/* Looks up the functions of AttoXPScreen. Call it first, on the UI thread, with one. */
axp_ui_result jni_prepare(JNIEnv *env, jobject screen);
/* Draws on `screen`, a global reference, or NULL for the only one. */
void jni_adapter(axp_adapter_v1 *adapter, jobject screen);
/* Its ctx is such a reference, too. */
extern const axp_smoke_driver jni_smoke_driver;
#endif
