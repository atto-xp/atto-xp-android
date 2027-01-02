/* JNI bridge between the C runtime and AttoXPScreen. Text crosses as byte[]
 * because NewStringUTF takes modified UTF-8, which cannot carry emoji. A Java
 * exception raised by a callback never unwinds through C: it is cleared here and
 * reported as an adapter failure, which quarantines the app. */
#include "attoxp_jni.h"
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include "attoxp_wire_v1.h"

static JavaVM *g_vm;
static jobject g_host;
static axp_app *g_app;
static pthread_t g_ui_thread;
/* Of AttoXPScreen. */
static jmethodID g_post_drain, g_create, g_set_text, g_remove, g_quarantined, g_press, g_read, g_ready, g_pick,
    g_type, g_committed;

/* post_drain alone can arrive off the UI thread, possibly on a detached one. */
static JNIEnv *current_env(int *attached) {
  JNIEnv *env = NULL;
  *attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) return env;
  if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) == JNI_OK) {
    *attached = 1;
    return env;
  }
  return NULL;
}
static void release_env(int attached) {
  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}
#ifndef AXP_APP_PROCESS
static pthread_mutex_t g_host_ref_mu = PTHREAD_MUTEX_INITIALIZER;
/* A detached Java global reference must never be used by a background
 * post_drain callback. Duplicate it as a local ref while holding the same
 * mutex used by the main-thread lifecycle teardown. */
static void drop_host(JNIEnv *env) {
  pthread_mutex_lock(&g_host_ref_mu);
  jobject retired = g_host;
  g_host = NULL;
  pthread_mutex_unlock(&g_host_ref_mu);
  if (retired) (*env)->DeleteGlobalRef(env, retired);
}
#endif
int jni_threw(JNIEnv *env) {
  if (!(*env)->ExceptionCheck(env)) return 0;
  (*env)->ExceptionDescribe(env);
  (*env)->ExceptionClear(env);
  return 1;
}
jbyteArray jni_bytes(JNIEnv *env, const char *text) {
  const jsize len = (jsize)strlen(text);
  jbyteArray bytes = (*env)->NewByteArray(env, len);
  if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, len, (const jbyte *)text);
  return bytes;
}

static int is_ui(void *ctx) { (void)ctx; return pthread_equal(pthread_self(), g_ui_thread); }

#ifndef AXP_APP_PROCESS /* there, nothing is posted */
static void post_drain(void *ctx, axp_app *app) {
  (void)ctx; (void)app;
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return;
  pthread_mutex_lock(&g_host_ref_mu);
  jobject host = g_host ? (*env)->NewLocalRef(env, g_host) : NULL;
  pthread_mutex_unlock(&g_host_ref_mu);
  if (host) {
    (*env)->CallVoidMethod(env, host, g_post_drain);
    jni_threw(env);
    (*env)->DeleteLocalRef(env, host);
  } else {
    jni_threw(env);
  }
  release_env(attached);
}

#endif

/* An app that is an Atto process has several screens, and ctx is a global reference to one.
 * Any other app has one screen, and no ctx. */
static jobject screen_of(void *ctx) { return ctx ? (jobject)ctx : g_host; }

static axp_ui_result status_from(JNIEnv *env, jint status) {
  return jni_threw(env) ? AXP_UI_UNSUPPORTED : (axp_ui_result)status;
}

static axp_ui_result create_node(void *ctx, uint32_t id, uint32_t kind, uint32_t parent,
                                 const char *text, const axp_ui_handle_v1 *token) {
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return AXP_UI_UNSUPPORTED;
  jbyteArray bytes = jni_bytes(env, text);
  if (!bytes) { jni_threw(env); release_env(attached); return AXP_UI_QUOTA; }
  const axp_ui_handle_v1 none = {0, 0, 0};
  const axp_ui_handle_v1 *t = token ? token : &none;
  const jint status = (*env)->CallIntMethod(env, screen_of(ctx), g_create, (jint)id, (jint)kind, (jint)parent, bytes,
                                            (jlong)t->nonce_hi, (jlong)t->nonce_lo, (jlong)t->generation);
  const axp_ui_result result = status_from(env, status);
  (*env)->DeleteLocalRef(env, bytes);
  release_env(attached);
  return result;
}

static axp_ui_result set_text(void *ctx, uint32_t id, const char *text) {
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return AXP_UI_UNSUPPORTED;
  jbyteArray bytes = jni_bytes(env, text);
  if (!bytes) { jni_threw(env); release_env(attached); return AXP_UI_QUOTA; }
  const jint status = (*env)->CallIntMethod(env, screen_of(ctx), g_set_text, (jint)id, bytes);
  const axp_ui_result result = status_from(env, status);
  (*env)->DeleteLocalRef(env, bytes);
  release_env(attached);
  return result;
}

static axp_ui_result remove_node(void *ctx, uint32_t id) {
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return AXP_UI_UNSUPPORTED;
  const jint status = (*env)->CallIntMethod(env, screen_of(ctx), g_remove, (jint)id);
  const axp_ui_result result = status_from(env, status);
  release_env(attached);
  return result;
}

static void committed(void *ctx, uint64_t revision) {
  (void)revision;
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return;
  (*env)->CallVoidMethod(env, screen_of(ctx), g_committed);
  jni_threw(env);
  release_env(attached);
}

static void quarantined(void *ctx, axp_ui_result why) {
  int attached;
  JNIEnv *env = current_env(&attached);
  if (!env) return;
  (*env)->CallVoidMethod(env, screen_of(ctx), g_quarantined, (jint)why);
  jni_threw(env);
  release_env(attached);
}

axp_ui_result jni_prepare(JNIEnv *env, jobject screen) {
  if ((*env)->GetJavaVM(env, &g_vm) != JNI_OK) return AXP_UI_UNSUPPORTED;
  g_ui_thread = pthread_self();
  jclass cls = (*env)->GetObjectClass(env, screen);
  if (!cls) { jni_threw(env); return AXP_UI_UNSUPPORTED; }
  g_post_drain = (*env)->GetMethodID(env, cls, "postDrain", "()V");
  g_create = (*env)->GetMethodID(env, cls, "createNode", "(III[BJJJ)I");
  g_set_text = (*env)->GetMethodID(env, cls, "setText", "(I[B)I");
  g_remove = (*env)->GetMethodID(env, cls, "removeNode", "(I)I");
  g_quarantined = (*env)->GetMethodID(env, cls, "quarantined", "(I)V");
  g_press = (*env)->GetMethodID(env, cls, "smokePress", "(I)Z");
  g_read = (*env)->GetMethodID(env, cls, "smokeRead", "(I)[B");
  g_ready = (*env)->GetMethodID(env, cls, "smokeReady", "()Z");
  g_pick = (*env)->GetMethodID(env, cls, "smokePick", "(IJ)Z");
  g_type = (*env)->GetMethodID(env, cls, "smokeType", "(I[B)Z");
  g_committed = (*env)->GetMethodID(env, cls, "committed", "()V");
  (*env)->DeleteLocalRef(env, cls);
  const int unresolved = !g_post_drain || !g_create || !g_set_text ||
      !g_remove || !g_quarantined || !g_press || !g_read || !g_ready || !g_pick ||
      !g_type || !g_committed;
  return jni_threw(env) || unresolved ? AXP_UI_UNSUPPORTED : AXP_UI_OK;
}

void jni_adapter(axp_adapter_v1 *adapter, jobject screen) {
  *adapter = (axp_adapter_v1){
      sizeof *adapter, 0, screen, is_ui, NULL, create_node, set_text, remove_node, committed, quarantined,
  };
}

JNIEXPORT jboolean JNICALL KOTLIN_FN(isProcess)(JNIEnv *env, jobject self) {
  (void)env; (void)self;
#ifdef AXP_APP_PROCESS
  return JNI_TRUE;
#else
  return JNI_FALSE;
#endif
}

#ifndef AXP_APP_PROCESS
static axp_smoke g_smoke;

JNIEXPORT jint JNICALL KOTLIN_FN(start)(JNIEnv *env, jobject self, jobject host) {
  (void)self;
  if (g_app) return AXP_UI_BAD_ARGUMENT;
  jobject new_host = (*env)->NewGlobalRef(env, host);
  if (!new_host) { jni_threw(env); return AXP_UI_QUOTA; }
  pthread_mutex_lock(&g_host_ref_mu);
  g_host = new_host;
  pthread_mutex_unlock(&g_host_ref_mu);
  const axp_ui_result prepared = jni_prepare(env, host);
  if (prepared != AXP_UI_OK) {
    drop_host(env);
    return prepared;
  }
  axp_adapter_v1 adapter;
  jni_adapter(&adapter, NULL);
  adapter.post_drain = post_drain;
  axp_app *app = NULL;
  const axp_ui_result created = axp_app_create(axp_guest_linked(), &adapter, &app);
  if (created != AXP_UI_OK) {
    drop_host(env);
    return created;
  }
  g_app = app;
  const axp_ui_result started = axp_app_start(app);
  if (started != AXP_UI_OK) {
    /* An init/render error can leave a quarantined allocated app.
     * Clean the native scene and the retained Java host on every failure. */
    axp_app_close(app);
    axp_app_destroy(app);
    g_app = NULL;
    drop_host(env);
  }
  return started;
}

#endif

/* `screen` is AttoXPScreen.app. */
static axp_app *app_of(jlong screen) { return screen ? (axp_app *)(uintptr_t)screen : g_app; }

JNIEXPORT jint JNICALL KOTLIN_FN(press)(JNIEnv *env, jobject self, jlong screen, jlong hi, jlong lo, jlong generation) {
  (void)env; (void)self;
  axp_app *app = app_of(screen);
  if (!app) return AXP_UI_CLOSED_SCENE;
  const axp_ui_handle_v1 token = {(uint64_t)hi, (uint64_t)lo, (uint64_t)generation};
  return axp_app_press(app, token);
}

JNIEXPORT jint JNICALL KOTLIN_FN(pressSlider)(JNIEnv *env, jobject self, jlong screen, jlong hi, jlong lo, jlong generation,
                                             jlong value) {
  (void)env; (void)self;
  axp_app *app = app_of(screen);
  if (!app) return AXP_UI_CLOSED_SCENE;
  const axp_ui_handle_v1 token = {(uint64_t)hi, (uint64_t)lo, (uint64_t)generation};
  return axp_app_press_slider(app, token, value);
}

/* {value, min, max}, or null if the text is not a valid slider. */
JNIEXPORT jlongArray JNICALL KOTLIN_FN(parseSlider)(JNIEnv *env, jobject self, jbyteArray text) {
  (void)self;
  jbyte bytes[AXP_UI_MAX_TEXT_BYTES];
  const jsize len = (*env)->GetArrayLength(env, text);
  if ((size_t)len > sizeof bytes) return NULL;
  (*env)->GetByteArrayRegion(env, text, 0, len, bytes);
  axp_wire_slider slider;
  if (!axp_wire_parse_slider((const uint8_t *)bytes, (size_t)len, &slider)) return NULL;
  const jlong parts[] = {slider.value, slider.min, slider.max};
  jlongArray result = (*env)->NewLongArray(env, 3);
  if (result) (*env)->SetLongArrayRegion(env, result, 0, 3, parts);
  return result;
}

JNIEXPORT jlong JNICALL KOTLIN_FN(field)(JNIEnv *env, jobject self, jlong screen, jlong hi, jlong lo, jlong generation) {
  (void)env; (void)self;
  const axp_ui_handle_v1 token = {(uint64_t)hi, (uint64_t)lo, (uint64_t)generation};
  axp_app *app = app_of(screen);
  return app ? axp_app_field(app, token) : 0;
}

JNIEXPORT jint JNICALL KOTLIN_FN(edit)(JNIEnv *env, jobject self, jlong screen, jlong hi, jlong lo, jlong generation,
                                      jlong revision, jbyteArray text) {
  (void)self;
  axp_app *app = app_of(screen);
  if (!app) return AXP_UI_CLOSED_SCENE;
  jbyte bytes[AXP_UI_MAX_FIELD_BYTES];
  const jsize len = (*env)->GetArrayLength(env, text);
  if ((size_t)len > sizeof bytes) return AXP_UI_BAD_ARGUMENT;
  (*env)->GetByteArrayRegion(env, text, 0, len, bytes);
  const axp_ui_handle_v1 token = {(uint64_t)hi, (uint64_t)lo, (uint64_t)generation};
  return axp_app_edit(app, token, revision, (const char *)bytes, (size_t)len);
}

/* {label length, revision, contents offset}, or null if the text is not a valid field. */
JNIEXPORT jlongArray JNICALL KOTLIN_FN(parseField)(JNIEnv *env, jobject self, jbyteArray text) {
  (void)self;
  /* The runtime puts what the user typed after the guest's label and revision. */
  jbyte bytes[AXP_UI_MAX_TEXT_BYTES + AXP_UI_MAX_FIELD_BYTES];
  const jsize len = (*env)->GetArrayLength(env, text);
  if ((size_t)len > sizeof bytes) return NULL;
  (*env)->GetByteArrayRegion(env, text, 0, len, bytes);
  axp_wire_field field;
  if (!axp_wire_parse_field((const uint8_t *)bytes, (size_t)len, &field)) return NULL;
  const jlong parts[] = {(jlong)field.label_len, field.revision, (jlong)(field.contents - (const uint8_t *)bytes)};
  jlongArray result = (*env)->NewLongArray(env, 3);
  if (result) (*env)->SetLongArrayRegion(env, result, 0, 3, parts);
  return result;
}

#ifndef AXP_APP_PROCESS
JNIEXPORT jint JNICALL KOTLIN_FN(drain)(JNIEnv *env, jobject self) {
  (void)env; (void)self;
  return g_app ? axp_app_drain(g_app) : AXP_UI_CLOSED_SCENE;
}

JNIEXPORT void JNICALL KOTLIN_FN(stop)(JNIEnv *env, jobject self) {
  (void)self;
  axp_app *closing = g_app;
  g_app = NULL;
  if (closing) {
    axp_app_close(closing);
    axp_app_destroy(closing);
  }
  drop_host(env);
}

#endif

static int smoke_press(void *ctx, uint32_t node) {
  int attached; /* never: this is the UI thread */
  JNIEnv *env = current_env(&attached);
  const jboolean ok = (*env)->CallBooleanMethod(env, screen_of(ctx), g_press, (jint)node);
  return !jni_threw(env) && ok;
}

static int smoke_pick(void *ctx, uint32_t node, int64_t value) {
  int attached; /* never: this is the UI thread */
  JNIEnv *env = current_env(&attached);
  const jboolean ok = (*env)->CallBooleanMethod(env, screen_of(ctx), g_pick, (jint)node, (jlong)value);
  return !jni_threw(env) && ok;
}

static int smoke_type(void *ctx, uint32_t node, const char *text) {
  int attached; /* never: this is the UI thread */
  JNIEnv *env = current_env(&attached);
  jbyteArray bytes = jni_bytes(env, text);
  if (!bytes) { jni_threw(env); return 0; }
  const jboolean ok = (*env)->CallBooleanMethod(env, screen_of(ctx), g_type, (jint)node, bytes);
  const int typed = !jni_threw(env) && ok;
  (*env)->DeleteLocalRef(env, bytes);
  return typed;
}

static int smoke_read(void *ctx, uint32_t node, char *out, size_t capacity) {
  int attached; /* never: this is the UI thread */
  JNIEnv *env = current_env(&attached);
  jbyteArray bytes = (jbyteArray)(*env)->CallObjectMethod(env, screen_of(ctx), g_read, (jint)node);
  if (jni_threw(env) || !bytes) return 0;
  const jsize len = (*env)->GetArrayLength(env, bytes);
  int ok = 0;
  if ((size_t)len < capacity) {
    (*env)->GetByteArrayRegion(env, bytes, 0, len, (jbyte *)out);
    out[len] = '\0';
    ok = 1;
  }
  (*env)->DeleteLocalRef(env, bytes);
  return ok;
}

static int smoke_ready(void *ctx) {
  int attached; /* never: this is the UI thread */
  JNIEnv *env = current_env(&attached);
  const jboolean ok = (*env)->CallBooleanMethod(env, screen_of(ctx), g_ready);
  return !jni_threw(env) && ok;
}

const axp_smoke_driver jni_smoke_driver = {NULL, smoke_press, smoke_read, smoke_ready, smoke_pick, smoke_type};

#ifndef AXP_APP_PROCESS
JNIEXPORT void JNICALL KOTLIN_FN(smokeBegin)(JNIEnv *env, jobject self) {
  (void)env; (void)self;
  axp_smoke_begin(&g_smoke, axp_smoke_linked());
}

JNIEXPORT jint JNICALL KOTLIN_FN(smokeTick)(JNIEnv *env, jobject self) {
  (void)env; (void)self;
  if (!g_app) return AXP_SMOKE_FAIL;
  return (jint)axp_smoke_tick(&g_smoke, g_app, &jni_smoke_driver);
}

JNIEXPORT jstring JNICALL KOTLIN_FN(smokeReport)(JNIEnv *env, jobject self, jstring target) {
  (void)self;
  const char *name = (*env)->GetStringUTFChars(env, target, NULL);
  char line[512];
  axp_smoke_report(&g_smoke, g_app, name ? name : "android", line, sizeof line);
  if (name) (*env)->ReleaseStringUTFChars(env, target, name);
  return (*env)->NewStringUTF(env, line);
}
#endif
