/*
 * Prism TV's sound decoder: FFmpeg's audio decoders (an LGPL build, scripts/build-ac3.sh) for the sound the box can
 * neither decode nor send on as it is (TrueHD, DTS, Dolby on a box without Dolby's decoders), as Kodi decodes it.
 *
 * Adapted from Media3's decoder_ffmpeg (libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc, Media3 1.5.1):
 *
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changed for Prism TV: plain C, Prism TV's class names, the output written after what an earlier frame of the same
 * packet wrote when the buffer grows, the samples the resampler gave counted, no logging of anything but errors.
 */
#include <android/log.h>
#include <jni.h>
#include <stdlib.h>

#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/mem.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>

#define TAG "PrismSound"
#define LOGE(...) ((void)__android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__))

#define ERROR_INVALID_DATA (-1)
#define ERROR_OTHER (-2)

static jmethodID grow_method;

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return -1;
    jclass c = (*env)->FindClass(env, "com/prismtv/player/FfAudioDecoder");
    if (!c) return -1;
    grow_method = (*env)->GetMethodID(env, c, "growOutputBuffer",
                                      "(Landroidx/media3/decoder/SimpleDecoderOutputBuffer;I)Ljava/nio/ByteBuffer;");
    if (!grow_method) return -1;
    return JNI_VERSION_1_6;
}

static void log_error(const char *where, int error) {
    char text[256];
    av_strerror(error, text, sizeof(text));
    LOGE("%s: %s", where, text);
}

static int plain_error(int error) { return error == AVERROR_INVALIDDATA ? ERROR_INVALID_DATA : ERROR_OTHER; }

static const AVCodec *decoder_named(JNIEnv *env, jstring name) {
    if (!name) return NULL;
    const char *chars = (*env)->GetStringUTFChars(env, name, NULL);
    const AVCodec *codec = avcodec_find_decoder_by_name(chars);
    (*env)->ReleaseStringUTFChars(env, name, chars);
    return codec;
}

static void release(AVCodecContext *c) {
    if (!c) return;
    SwrContext *swr = (SwrContext *)c->opaque;
    if (swr) {
        swr_free(&swr);
        c->opaque = NULL;
    }
    avcodec_free_context(&c);
}

static AVCodecContext *make(JNIEnv *env, const AVCodec *codec, jbyteArray extra, jboolean out_float) {
    AVCodecContext *c = avcodec_alloc_context3(codec);
    if (!c) return NULL;
    c->request_sample_fmt = out_float ? AV_SAMPLE_FMT_FLT : AV_SAMPLE_FMT_S16;
    if (extra) {
        jsize size = (*env)->GetArrayLength(env, extra);
        c->extradata = (uint8_t *)av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!c->extradata) {
            release(c);
            return NULL;
        }
        c->extradata_size = size;
        (*env)->GetByteArrayRegion(env, extra, 0, size, (jbyte *)c->extradata);
    }
    c->err_recognition = AV_EF_IGNORE_ERR;
    int r = avcodec_open2(c, codec, NULL);
    if (r < 0) {
        log_error("avcodec_open2", r);
        release(c);
        return NULL;
    }
    return c;
}

JNIEXPORT jstring JNICALL Java_com_prismtv_player_FfNative_version(JNIEnv *env, jobject thiz) {
    (void)thiz;
    return (*env)->NewStringUTF(env, LIBAVCODEC_IDENT);
}

JNIEXPORT jint JNICALL Java_com_prismtv_player_FfNative_padding(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jint)AV_INPUT_BUFFER_PADDING_SIZE;
}

JNIEXPORT jboolean JNICALL Java_com_prismtv_player_FfNative_hasDecoder(JNIEnv *env, jobject thiz, jstring name) {
    (void)thiz;
    return decoder_named(env, name) != NULL;
}

JNIEXPORT jlong JNICALL Java_com_prismtv_player_FfAudioDecoder_ffOpen(JNIEnv *env, jobject thiz, jstring name,
                                                                    jbyteArray extra, jboolean out_float) {
    (void)thiz;
    const AVCodec *codec = decoder_named(env, name);
    if (!codec) {
        LOGE("no such decoder");
        return 0;
    }
    return (jlong)(intptr_t)make(env, codec, extra, out_float);
}

/* Decodes one packet into out (out_size bytes; grown through Java when the samples need more): bytes written, or an
 * ERROR_ value. */
static int decode_packet(JNIEnv *env, jobject thiz, jobject out_buffer, AVCodecContext *c, AVPacket *packet,
                         uint8_t *out, int out_size) {
    int r = avcodec_send_packet(c, packet);
    if (r) {
        log_error("avcodec_send_packet", r);
        return plain_error(r);
    }
    int total = 0;
    for (;;) {
        AVFrame *frame = av_frame_alloc();
        if (!frame) return ERROR_INVALID_DATA;
        r = avcodec_receive_frame(c, frame);
        if (r) {
            av_frame_free(&frame);
            if (r == AVERROR(EAGAIN) || r == AVERROR_EOF) break;
            log_error("avcodec_receive_frame", r);
            return plain_error(r);
        }
        int channels = c->ch_layout.nb_channels;
        SwrContext *swr = (SwrContext *)c->opaque;
        if (!swr) {
            r = swr_alloc_set_opts2(&swr, &c->ch_layout, c->request_sample_fmt, c->sample_rate, &c->ch_layout,
                                    c->sample_fmt, c->sample_rate, 0, NULL);
            if (r < 0 || (r = swr_init(swr)) < 0) {
                log_error("swr", r);
                swr_free(&swr);
                av_frame_free(&frame);
                return plain_error(r);
            }
            c->opaque = swr;
        }
        int bytes = av_get_bytes_per_sample(c->request_sample_fmt);
        int samples = swr_get_out_samples(swr, frame->nb_samples);
        int need = bytes * channels * samples;
        if (total + need > out_size) {
            out_size = total + need;
            jobject grown = (*env)->CallObjectMethod(env, thiz, grow_method, out_buffer, out_size);
            if ((*env)->ExceptionCheck(env) || !grown) {
                (*env)->ExceptionClear(env);
                LOGE("the output buffer could not grow");
                av_frame_free(&frame);
                return ERROR_OTHER;
            }
            /* the grown buffer holds what was written so far: carry on after it */
            out = (uint8_t *)(*env)->GetDirectBufferAddress(env, grown) + total;
        }
        r = swr_convert(swr, &out, samples, (const uint8_t **)frame->extended_data, frame->nb_samples);
        av_frame_free(&frame);
        if (r < 0) {
            log_error("swr_convert", r);
            return ERROR_INVALID_DATA;
        }
        int written = r * channels * bytes;
        out += written;
        total += written;
    }
    return total;
}

JNIEXPORT jint JNICALL Java_com_prismtv_player_FfAudioDecoder_ffDecode(JNIEnv *env, jobject thiz, jlong context,
                                                                     jobject in, jint in_size, jobject out_buffer,
                                                                     jobject out, jint out_size) {
    AVCodecContext *c = (AVCodecContext *)(intptr_t)context;
    if (!c || !in || !out_buffer || !out || in_size < 0 || out_size < 0) return ERROR_OTHER;
    AVPacket *packet = av_packet_alloc();
    if (!packet) return ERROR_OTHER;
    packet->data = (uint8_t *)(*env)->GetDirectBufferAddress(env, in);
    packet->size = in_size;
    int r = decode_packet(env, thiz, out_buffer, c, packet, (uint8_t *)(*env)->GetDirectBufferAddress(env, out), out_size);
    av_packet_free(&packet);
    return r;
}

JNIEXPORT jint JNICALL Java_com_prismtv_player_FfAudioDecoder_ffChannels(JNIEnv *env, jobject thiz, jlong context) {
    (void)env;
    (void)thiz;
    AVCodecContext *c = (AVCodecContext *)(intptr_t)context;
    return c ? c->ch_layout.nb_channels : -1;
}

JNIEXPORT jint JNICALL Java_com_prismtv_player_FfAudioDecoder_ffRate(JNIEnv *env, jobject thiz, jlong context) {
    (void)env;
    (void)thiz;
    AVCodecContext *c = (AVCodecContext *)(intptr_t)context;
    return c ? c->sample_rate : -1;
}

JNIEXPORT jlong JNICALL Java_com_prismtv_player_FfAudioDecoder_ffReset(JNIEnv *env, jobject thiz, jlong context,
                                                                     jbyteArray extra) {
    (void)thiz;
    AVCodecContext *c = (AVCodecContext *)(intptr_t)context;
    if (!c) return 0;
    if (c->codec_id == AV_CODEC_ID_TRUEHD) {
        /* TrueHD does not flush cleanly (Media3's note): a new decoder */
        jboolean out_float = c->request_sample_fmt == AV_SAMPLE_FMT_FLT;
        enum AVCodecID id = c->codec_id;
        release(c);
        const AVCodec *codec = avcodec_find_decoder(id);
        return codec ? (jlong)(intptr_t)make(env, codec, extra, out_float) : 0;
    }
    avcodec_flush_buffers(c);
    return context;
}

JNIEXPORT void JNICALL Java_com_prismtv_player_FfAudioDecoder_ffClose(JNIEnv *env, jobject thiz, jlong context) {
    (void)env;
    (void)thiz;
    release((AVCodecContext *)(intptr_t)context);
}
