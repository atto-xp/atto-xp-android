/* JNI bridge between attoxp_atto_app.h and AttoXPProcess: an app that is an Atto process. All
 * of this runs on the UI thread, whose looper also says when the app has printed something. */
#include <android/log.h>
#include <android/looper.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "attoxp_atto_app.h"
#include "attoxp_jni.h"
#include "attoxp_screen_smoke.h"

#define TAG "AttoXP"
#define END_MS 5000

static JavaVM *g_vm;
static jobject g_host; /* AttoXPProcess */
static axp_atto_app *g_process;
static ALooper *g_looper;
static int g_blocked = -1;
static axp_screen_smoke g_smoke;
static int g_testing;
static jmethodID g_open, g_opened, g_focus, g_close, g_back, g_ended;
static struct { jobject screen; char name[AXP_PROCESS_MAX_NAME_BYTES + 1]; } g_screens[AXP_PROCESS_MAX_SCREENS];

static JNIEnv *env_here(void) {
  JNIEnv *env = NULL;
  (*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6);
  return env;
}

static axp_ui_result open_screen(void *ctx, const char *name, const char *title, axp_adapter_v1 *adapter) {
  (void)ctx;
  JNIEnv *env = env_here();
  unsigned at = 0;
  while (at < AXP_PROCESS_MAX_SCREENS && g_screens[at].screen) ++at;
  if (at == AXP_PROCESS_MAX_SCREENS) return AXP_UI_QUOTA;
  jbyteArray bytes = jni_bytes(env, title);
  if (!bytes) { jni_threw(env); return AXP_UI_QUOTA; }
  jobject made = (*env)->CallObjectMethod(env, g_host, g_open, bytes);
  const int failed = jni_threw(env) || !made;
  (*env)->DeleteLocalRef(env, bytes);
  if (failed) return AXP_UI_UNSUPPORTED;
  jobject screen = (*env)->NewGlobalRef(env, made);
  (*env)->DeleteLocalRef(env, made);
  if (!screen || jni_prepare(env, screen) != AXP_UI_OK) {
    jni_threw(env);
    if (screen) (*env)->DeleteGlobalRef(env, screen);
    return AXP_UI_UNSUPPORTED;
  }
  if (!g_opened) {
    jclass cls = (*env)->GetObjectClass(env, screen);
    g_opened = (*env)->GetMethodID(env, cls, "opened", "(J)V");
    (*env)->DeleteLocalRef(env, cls);
  }
  g_screens[at].screen = screen;
  snprintf(g_screens[at].name, sizeof g_screens[at].name, "%s", name);
  jni_adapter(adapter, screen);
  return AXP_UI_OK;
}
static void opened(void *ctx, void *screen, axp_app *app) {
  (void)ctx;
  JNIEnv *env = env_here();
  (*env)->CallVoidMethod(env, (jobject)screen, g_opened, (jlong)(uintptr_t)app);
  jni_threw(env);
}
static void focus_screen(void *ctx, void *screen) {
  (void)ctx;
  JNIEnv *env = env_here();
  (*env)->CallVoidMethod(env, g_host, g_focus, (jobject)screen);
  jni_threw(env);
}
static void close_screen(void *ctx, void *screen) {
  (void)ctx;
  JNIEnv *env = env_here();
  (*env)->CallVoidMethod(env, g_host, g_close, (jobject)screen);
  jni_threw(env);
  for (unsigned i = 0; i < AXP_PROCESS_MAX_SCREENS; ++i)
    if (g_screens[i].screen == screen) g_screens[i].screen = NULL;
  (*env)->DeleteGlobalRef(env, (jobject)screen);
}
static void log_line(void *ctx, const char *line, size_t len) {
  (void)ctx;
  __android_log_print(ANDROID_LOG_INFO, TAG, "%.*s", (int)(len < 4000 ? len : 4000), line);
}

static void end_process(void) {
  if (!g_process) return;
  ALooper_removeFd(g_looper, axp_atto_app_output(g_process));
  ALooper_removeFd(g_looper, axp_atto_app_errors(g_process));
  if (g_blocked >= 0) ALooper_removeFd(g_looper, g_blocked);
  g_blocked = -1;
  axp_atto_app *ending = g_process;
  g_process = NULL;
  const int code = axp_atto_app_stop(ending, END_MS);
  if (code < 0) { /* its threads still run, so nothing of it may be used again */
    __android_log_print(ANDROID_LOG_ERROR, TAG, "the app does not end");
    _Exit(1);
  }
  JNIEnv *env = env_here();
  jstring report = NULL;
  if (g_testing) {
    char line[1024];
    axp_screen_smoke_ended(&g_smoke, code);
    axp_screen_smoke_report(&g_smoke, "android", line, sizeof line);
    for (char *at = line; *at; ++at)
      if ((unsigned char)*at >= 128) *at = '?'; /* NewStringUTF takes no other UTF-8 */
    report = (*env)->NewStringUTF(env, line);
  }
  (*env)->CallVoidMethod(env, g_host, g_ended, (jint)code, report);
  jni_threw(env);
  (*env)->DeleteGlobalRef(env, g_host);
  g_host = NULL;
}

static void run(void) {
  if (g_process && !axp_atto_app_run(g_process)) end_process();
}
static int on_output(int fd, int events, void *data) {
  (void)fd; (void)events; (void)data;
  run();
  return g_process != NULL; /* 0 removes it, and end_process has done that too */
}
static int on_unblocked(int fd, int events, void *data) {
  (void)fd; (void)events; (void)data;
  g_blocked = -1;
  run();
  return 0;
}
/* The app reads more slowly than the user acts. */
static void events_waiting(void *ctx, axp_process *process) {
  (void)ctx; (void)process;
  const int fd = g_process ? axp_atto_app_blocked_input(g_process) : -1;
  if (fd < 0 || g_blocked >= 0) return;
  g_blocked = fd;
  ALooper_addFd(g_looper, fd, ALOOPER_POLL_CALLBACK, ALOOPER_EVENT_OUTPUT, on_unblocked, NULL);
}

JNIEXPORT jint JNICALL KOTLIN_FN(processStart)(JNIEnv *env, jobject self, jobject host, jbyteArray folder, jint smoke) {
  (void)self;
  char path[1024];
  const jsize len = (*env)->GetArrayLength(env, folder);
  if (g_process || (size_t)len >= sizeof path || (*env)->GetJavaVM(env, &g_vm) != JNI_OK) return AXP_UI_BAD_ARGUMENT;
  (*env)->GetByteArrayRegion(env, folder, 0, len, (jbyte *)path);
  path[len] = '\0';
  jclass cls = (*env)->GetObjectClass(env, host);
#define SCREEN "Lorg/attoxp/android/AttoXPScreen;"
  g_open = (*env)->GetMethodID(env, cls, "openScreen", "([B)" SCREEN);
  g_focus = (*env)->GetMethodID(env, cls, "focusScreen", "(" SCREEN ")V");
  g_close = (*env)->GetMethodID(env, cls, "closeScreen", "(" SCREEN ")V");
  g_back = (*env)->GetMethodID(env, cls, "smokeBack", "(" SCREEN ")V");
  g_ended = (*env)->GetMethodID(env, cls, "ended", "(ILjava/lang/String;)V");
#undef SCREEN
  (*env)->DeleteLocalRef(env, cls);
  if (jni_threw(env) || !g_open || !g_focus || !g_close || !g_back || !g_ended) return AXP_UI_UNSUPPORTED;
  g_looper = ALooper_forThread();
  g_host = (*env)->NewGlobalRef(env, host);
  if (!g_looper || !g_host) { jni_threw(env); return AXP_UI_UNSUPPORTED; }
  const axp_process_host_v1 calls = {
      sizeof calls, 0, NULL, open_screen, opened, focus_screen, close_screen, log_line, events_waiting,
  };
  const axp_ui_result started = axp_atto_app_start_with_data(&calls, path, &g_process);
  if (started != AXP_UI_OK) {
    (*env)->DeleteGlobalRef(env, g_host);
    g_host = NULL;
    return started;
  }
  const int readable = ALOOPER_EVENT_INPUT;
  ALooper_addFd(g_looper, axp_atto_app_output(g_process), ALOOPER_POLL_CALLBACK, readable, on_output, NULL);
  ALooper_addFd(g_looper, axp_atto_app_errors(g_process), ALOOPER_POLL_CALLBACK, readable, on_output, NULL);
  g_testing = smoke > 0;
  if (g_testing) {
    char number[16];
    snprintf(number, sizeof number, "%d", (int)smoke);
    setenv("AXP_SMOKE", number, 1); /* the app's smoke.c reads it */
    axp_screen_smoke_begin(&g_smoke, axp_screen_smoke_linked());
  }
  return AXP_UI_OK;
}

JNIEXPORT void JNICALL KOTLIN_FN(processClose)(JNIEnv *env, jobject self, jobject screen) {
  (void)self;
  for (unsigned i = 0; g_process && i < AXP_PROCESS_MAX_SCREENS; ++i) {
    if (!g_screens[i].screen || !(*env)->IsSameObject(env, g_screens[i].screen, screen)) continue;
    axp_process_close_screen(axp_atto_app_process(g_process), g_screens[i].screen);
    return;
  }
}

static void *smoke_screen(void *ctx, const char *name) {
  (void)ctx;
  for (unsigned i = 0; i < AXP_PROCESS_MAX_SCREENS; ++i)
    if (g_screens[i].screen && strcmp(g_screens[i].name, name) == 0) return g_screens[i].screen;
  return NULL;
}
static void smoke_back(void *ctx, void *screen) {
  (void)ctx;
  JNIEnv *env = env_here();
  (*env)->CallVoidMethod(env, g_host, g_back, (jobject)screen);
  jni_threw(env);
}
JNIEXPORT void JNICALL KOTLIN_FN(processSmokeTick)(JNIEnv *env, jobject self) {
  (void)env; (void)self;
  if (!g_process) return;
  const axp_screen_driver driver = {jni_smoke_driver, NULL, smoke_screen, smoke_back};
  if (axp_screen_smoke_tick(&g_smoke, &driver) == AXP_SMOKE_FAIL) end_process();
}
