/*
 * Prism TV's link to libmpv (libprismmpv.so): the second player, for what Media3 can't play (player/MpvEngine.kt).
 * libmpv (LGPL 2.1+, built with -Dgpl=false) and FFmpeg (LGPL) are separate shared libraries beside this one
 * (scripts/build-mpv.sh), so either can be swapped.
 *
 * A thin layer over mpv's client API (mpv/client.h): one mpv per handle, every call with the handle. Events are pulled
 * by the Kotlin side's own thread (waitEvent), so nothing here calls back into Java from mpv's threads. Written after
 * mpv-android's jni/ (MIT, Copyright (c) 2016 Ilya Zhuravlev, sfan5): the same order of setting the Java VM, the
 * app's context, the surface ("wid") and the VO.
 *
 * A link and its headers can hold a key: nothing here logs a command, an option's value or a property's value.
 */
#include <jni.h>
#include <locale.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <mpv/client.h>
#include <libavcodec/jni.h>

static JavaVM *java_vm;
static jobject app_context;

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    java_vm = vm;
    // FFmpeg's MediaCodec decoders (mpv's hwdec=mediacodec) and mpv's AudioTrack output find Java through this
    av_jni_set_java_vm(vm, NULL);
    return JNI_VERSION_1_6;
}

#define HANDLE(h) ((mpv_handle *) (intptr_t) (h))

JNIEXPORT jlong JNICALL
Java_com_prismtv_player_MpvNative_create(JNIEnv *env, jclass cls, jobject context, jstring logLevel) {
    (void) cls;
    // mpv reads numbers with the C locale's decimal point only
    setlocale(LC_NUMERIC, "C");
    if (!app_context && context) {
        app_context = (*env)->NewGlobalRef(env, context);
        if (app_context) av_jni_set_android_app_ctx(app_context, NULL);
    }
    mpv_handle *mpv = mpv_create();
    if (!mpv) return 0;
    if (logLevel) {
        const char *level = (*env)->GetStringUTFChars(env, logLevel, NULL);
        if (level) {
            mpv_request_log_messages(mpv, level);
            (*env)->ReleaseStringUTFChars(env, logLevel, level);
        }
    }
    return (jlong) (intptr_t) mpv;
}

JNIEXPORT jint JNICALL
Java_com_prismtv_player_MpvNative_initialize(JNIEnv *env, jclass cls, jlong h) {
    (void) env; (void) cls;
    return h ? mpv_initialize(HANDLE(h)) : MPV_ERROR_UNINITIALIZED;
}

JNIEXPORT void JNICALL
Java_com_prismtv_player_MpvNative_destroy(JNIEnv *env, jclass cls, jlong h) {
    (void) env; (void) cls;
    if (h) mpv_terminate_destroy(HANDLE(h));
}

JNIEXPORT void JNICALL
Java_com_prismtv_player_MpvNative_wakeup(JNIEnv *env, jclass cls, jlong h) {
    (void) env; (void) cls;
    if (h) mpv_wakeup(HANDLE(h));
}

typedef int (*setter)(mpv_handle *, const char *, const char *);

static jint set_string(JNIEnv *env, jlong h, jstring name, jstring value, setter set) {
    if (!h || !name || !value) return MPV_ERROR_INVALID_PARAMETER;
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    const char *v = (*env)->GetStringUTFChars(env, value, NULL);
    int r = (n && v) ? set(HANDLE(h), n, v) : MPV_ERROR_NOMEM;
    if (n) (*env)->ReleaseStringUTFChars(env, name, n);
    if (v) (*env)->ReleaseStringUTFChars(env, value, v);
    return r;
}

JNIEXPORT jint JNICALL
Java_com_prismtv_player_MpvNative_setOption(JNIEnv *env, jclass cls, jlong h, jstring name, jstring value) {
    (void) cls;
    return set_string(env, h, name, value, mpv_set_option_string);
}

JNIEXPORT jint JNICALL
Java_com_prismtv_player_MpvNative_setProperty(JNIEnv *env, jclass cls, jlong h, jstring name, jstring value) {
    (void) cls;
    return set_string(env, h, name, value, mpv_set_property_string);
}

JNIEXPORT jstring JNICALL
Java_com_prismtv_player_MpvNative_getProperty(JNIEnv *env, jclass cls, jlong h, jstring name) {
    (void) cls;
    if (!h || !name) return NULL;
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (!n) return NULL;
    char *v = mpv_get_property_string(HANDLE(h), n);
    (*env)->ReleaseStringUTFChars(env, name, n);
    if (!v) return NULL;
    jstring out = (*env)->NewStringUTF(env, v);
    mpv_free(v);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_prismtv_player_MpvNative_command(JNIEnv *env, jclass cls, jlong h, jobjectArray args) {
    (void) cls;
    if (!h || !args) return MPV_ERROR_INVALID_PARAMETER;
    enum { MOST = 32 };
    jsize count = (*env)->GetArrayLength(env, args);
    if (count <= 0 || count >= MOST) return MPV_ERROR_INVALID_PARAMETER;
    jstring strings[MOST] = {0};
    const char *words[MOST] = {0};
    int r = 0;
    for (jsize i = 0; i < count; i++) {
        strings[i] = (jstring) (*env)->GetObjectArrayElement(env, args, i);
        words[i] = strings[i] ? (*env)->GetStringUTFChars(env, strings[i], NULL) : NULL;
        if (!words[i]) { r = MPV_ERROR_INVALID_PARAMETER; break; }
    }
    if (r == 0) r = mpv_command(HANDLE(h), words);
    for (jsize i = 0; i < count; i++) {
        if (words[i]) (*env)->ReleaseStringUTFChars(env, strings[i], words[i]);
        if (strings[i]) (*env)->DeleteLocalRef(env, strings[i]);
    }
    return r;
}

JNIEXPORT jint JNICALL
Java_com_prismtv_player_MpvNative_observe(JNIEnv *env, jclass cls, jlong h, jstring name, jlong id) {
    (void) cls;
    if (!h || !name) return MPV_ERROR_INVALID_PARAMETER;
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (!n) return MPV_ERROR_NOMEM;
    // every property comes back as mpv's own words for it ("12.500000", "yes", "1920"), read by the Kotlin side
    int r = mpv_observe_property(HANDLE(h), (uint64_t) id, n, MPV_FORMAT_STRING);
    (*env)->ReleaseStringUTFChars(env, name, n);
    return r;
}

/** The surface to draw on (an android.view.Surface): mpv's "wid" is a global reference to it. */
JNIEXPORT jlong JNICALL
Java_com_prismtv_player_MpvNative_attachSurface(JNIEnv *env, jclass cls, jlong h, jobject surface) {
    (void) cls;
    if (!h || !surface) return 0;
    jobject ref = (*env)->NewGlobalRef(env, surface);
    if (!ref) return 0;
    int64_t wid = (int64_t) (intptr_t) ref;
    if (mpv_set_option(HANDLE(h), "wid", MPV_FORMAT_INT64, &wid) < 0) {
        (*env)->DeleteGlobalRef(env, ref);
        return 0;
    }
    return (jlong) (intptr_t) ref;
}

/** After the VO has let go of it ("vo" set to "null"): the surface's reference is dropped. */
JNIEXPORT void JNICALL
Java_com_prismtv_player_MpvNative_detachSurface(JNIEnv *env, jclass cls, jlong h, jlong ref) {
    (void) cls;
    if (h) {
        int64_t wid = 0;
        mpv_set_option(HANDLE(h), "wid", MPV_FORMAT_INT64, &wid);
    }
    if (ref) (*env)->DeleteGlobalRef(env, (jobject) (intptr_t) ref);
}

static jobjectArray words_of(JNIEnv *env, const char *a, const char *b, const char *c, const char *d) {
    jclass string = (*env)->FindClass(env, "java/lang/String");
    if (!string) return NULL;
    jobjectArray out = (*env)->NewObjectArray(env, 4, string, NULL);
    const char *all[4] = {a, b, c, d};
    for (int i = 0; out && i < 4; i++) {
        if (!all[i]) continue;
        jstring s = (*env)->NewStringUTF(env, all[i]);
        if (!s) {
            // not valid modified UTF-8 (a broken title tag): left out rather than failing the whole event
            (*env)->ExceptionClear(env);
            continue;
        }
        (*env)->SetObjectArrayElement(env, out, i, s);
        (*env)->DeleteLocalRef(env, s);
    }
    (*env)->DeleteLocalRef(env, string);
    return out;
}

/**
 * The next event, waiting up to [timeout] seconds: [event id, a, b, c] as words, or null when none came.
 * - property change (22): [22, name, value or null, observer id]
 * - end of file (7): [7, reason (0 end, 2 stopped, 3 quit, 4 error, 5 redirect), error words or null]
 * - log message (2): [2, level, prefix, text]
 * - anything else: [id]
 */
JNIEXPORT jobjectArray JNICALL
Java_com_prismtv_player_MpvNative_waitEvent(JNIEnv *env, jclass cls, jlong h, jdouble timeout) {
    (void) cls;
    if (!h) return NULL;
    mpv_event *e = mpv_wait_event(HANDLE(h), timeout);
    if (!e || e->event_id == MPV_EVENT_NONE) return NULL;
    char id[16], extra[32];
    snprintf(id, sizeof id, "%d", (int) e->event_id);
    switch (e->event_id) {
    case MPV_EVENT_PROPERTY_CHANGE: {
        mpv_event_property *p = e->data;
        const char *value = (p->format == MPV_FORMAT_STRING && p->data) ? *(const char **) p->data : NULL;
        snprintf(extra, sizeof extra, "%llu", (unsigned long long) e->reply_userdata);
        return words_of(env, id, p->name, value, extra);
    }
    case MPV_EVENT_END_FILE: {
        mpv_event_end_file *f = e->data;
        snprintf(extra, sizeof extra, "%d", (int) f->reason);
        return words_of(env, id, extra, f->reason == MPV_END_FILE_REASON_ERROR ? mpv_error_string(f->error) : NULL, NULL);
    }
    case MPV_EVENT_LOG_MESSAGE: {
        mpv_event_log_message *m = e->data;
        return words_of(env, id, m->level, m->prefix, m->text);
    }
    default:
        return words_of(env, id, NULL, NULL, NULL);
    }
}

JNIEXPORT jstring JNICALL
Java_com_prismtv_player_MpvNative_errorWords(JNIEnv *env, jclass cls, jint code) {
    (void) cls;
    return (*env)->NewStringUTF(env, mpv_error_string(code));
}
