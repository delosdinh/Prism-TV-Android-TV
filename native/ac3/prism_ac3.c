/*
 * Prism TV's Dolby encoder (libprismac3.so): plain 5.1 sound made AC-3 or E-AC-3 with FFmpeg's own encoders
 * (libavcodec's "ac3" and "eac3", LGPL 2.1), linked against FFmpeg's shared libraries (libavcodec.so, libavutil.so)
 * so they can be swapped. Settings › Playback › Surround AAC for soundbars; the player's ConvertSink calls it.
 *
 * One frame in: 1536 samples of each of 5.1's six channels as planar floats, in FFmpeg's "5.1(back)" order (front
 * left, front right, centre, LFE, back left, back right: Android's own 5.1 order). One syncframe out.
 */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/frame.h>

typedef struct {
    AVCodecContext *ctx;
    AVFrame *frame;
    AVPacket *packet;
} Encoder;

static void done(Encoder *e) {
    if (!e) return;
    if (e->packet) av_packet_free(&e->packet);
    if (e->frame) av_frame_free(&e->frame);
    if (e->ctx) avcodec_free_context(&e->ctx);
    free(e);
}

JNIEXPORT jlong JNICALL
Java_com_prismtv_player_Ac3Native_open(JNIEnv *env, jclass cls, jboolean eac3, jint rate, jint bitrate) {
    const AVCodec *codec = avcodec_find_encoder(eac3 ? AV_CODEC_ID_EAC3 : AV_CODEC_ID_AC3);
    if (!codec) return 0;
    Encoder *e = calloc(1, sizeof(Encoder));
    if (!e) return 0;
    e->ctx = avcodec_alloc_context3(codec);
    if (!e->ctx) { done(e); return 0; }
    AVChannelLayout layout = AV_CHANNEL_LAYOUT_5POINT1_BACK;
    e->ctx->sample_fmt = AV_SAMPLE_FMT_FLTP;
    e->ctx->sample_rate = rate;
    e->ctx->bit_rate = bitrate;
    if (av_channel_layout_copy(&e->ctx->ch_layout, &layout) < 0 || avcodec_open2(e->ctx, codec, NULL) < 0) {
        done(e);
        return 0;
    }
    e->frame = av_frame_alloc();
    e->packet = av_packet_alloc();
    if (!e->frame || !e->packet) { done(e); return 0; }
    e->frame->nb_samples = e->ctx->frame_size;
    e->frame->format = e->ctx->sample_fmt;
    e->frame->sample_rate = rate;
    if (av_channel_layout_copy(&e->frame->ch_layout, &layout) < 0 || av_frame_get_buffer(e->frame, 0) < 0) {
        done(e);
        return 0;
    }
    return (jlong)(intptr_t)e;
}

/* Samples a channel in one frame (1536). */
JNIEXPORT jint JNICALL
Java_com_prismtv_player_Ac3Native_frameSize(JNIEnv *env, jclass cls, jlong handle) {
    Encoder *e = (Encoder *)(intptr_t)handle;
    return e ? e->ctx->frame_size : 0;
}

/*
 * Encodes one frame ([planar]: six channels one after another, frameSize floats each) into [out]. Returns the
 * syncframe's length in bytes, 0 when the encoder gave none yet, or -1 on a failure (or [out] too small).
 */
JNIEXPORT jint JNICALL
Java_com_prismtv_player_Ac3Native_encode(JNIEnv *env, jclass cls, jlong handle, jfloatArray planar, jbyteArray out) {
    Encoder *e = (Encoder *)(intptr_t)handle;
    if (!e) return -1;
    int n = e->ctx->frame_size;
    if ((*env)->GetArrayLength(env, planar) < 6 * n) return -1;
    if (av_frame_make_writable(e->frame) < 0) return -1;
    for (int c = 0; c < 6; c++) {
        (*env)->GetFloatArrayRegion(env, planar, c * n, n, (jfloat *)e->frame->extended_data[c]);
    }
    if (avcodec_send_frame(e->ctx, e->frame) < 0) return -1;
    int got = avcodec_receive_packet(e->ctx, e->packet);
    if (got == AVERROR(EAGAIN)) return 0;
    if (got < 0) return -1;
    int size = e->packet->size;
    if (size > (*env)->GetArrayLength(env, out)) {
        av_packet_unref(e->packet);
        return -1;
    }
    (*env)->SetByteArrayRegion(env, out, 0, size, (const jbyte *)e->packet->data);
    av_packet_unref(e->packet);
    return size;
}

JNIEXPORT void JNICALL
Java_com_prismtv_player_Ac3Native_close(JNIEnv *env, jclass cls, jlong handle) {
    done((Encoder *)(intptr_t)handle);
}
