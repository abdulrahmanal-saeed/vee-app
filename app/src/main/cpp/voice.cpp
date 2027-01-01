#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <cmath>
#include "whisper.h"

extern "C" JNIEXPORT jlong JNICALL Java_app_vee_LocalDecoder_open(JNIEnv* env, jobject, jstring path) {
    const char* file=env->GetStringUTFChars(path,nullptr);
    if(!file) return 0;
    auto params=whisper_context_default_params();
    params.use_gpu=false;
    auto* ctx=whisper_init_from_file_with_params(file,params);
    env->ReleaseStringUTFChars(path,file);
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_app_vee_LocalDecoder_decode(JNIEnv* env,jobject,jlong handle,jshortArray pcm,jboolean short_context,jboolean guided) {
    auto* ctx=reinterpret_cast<whisper_context*>(handle);
    if(!ctx || !pcm) return nullptr;
    const auto len=env->GetArrayLength(pcm);
    if(len<3200 || len>320000) return nullptr;
    std::vector<jshort> samples(len);
    env->GetShortArrayRegion(pcm,0,len,samples.data());
    std::vector<float> audio;
    audio.reserve(len);
    // Limit gain and remove DC offset on quiet, short microphone recordings.
    float dc=0, peak=0;
    if(guided) {
        for(const auto s:samples) dc+=s;
        dc/=len;
        for(const auto s:samples) peak=std::max(peak,std::abs(s-dc));
    }
    const float gain=guided && peak>0 ? std::clamp(24576.f/peak,1.f,6.f) : 1.f;
    for(const auto s:samples) audio.push_back(std::clamp((s-dc)*gain/32768.f,-1.f,1.f));
    auto p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads=guided?4:3;
    // 512 encoder positions cover 10.24s at 16kHz. Keep extra padding for short commands.
    if(!guided && short_context && len<=96000 && whisper_n_audio_ctx(ctx)>=512) p.audio_ctx=512;
    p.no_context=true;
    p.no_timestamps=true;
    p.single_segment=true;
    // Command decoding uses the full encoder and no textual priming.
    p.n_max_text_ctx=0;
    p.language="ar";
    p.translate=false;
    p.print_progress=p.print_realtime=p.print_special=p.print_timestamps=false;
    p.temperature_inc=0;
    p.greedy.best_of=1;
    p.suppress_blank=true;
    p.max_tokens=guided && len<=96000 ? 60 : 110;
    if(whisper_full(ctx,p,audio.data(),len)!=0) return nullptr;
    std::string text;
    for(int i=0;i<whisper_full_n_segments(ctx);++i){
        if(whisper_full_get_segment_no_speech_prob(ctx,i)<0.7f)
            text+=whisper_full_get_segment_text(ctx,i);
    }
    auto bytes=env->NewByteArray(text.size());
    if(bytes) env->SetByteArrayRegion(bytes,0,text.size(),reinterpret_cast<const jbyte*>(text.data()));
    return bytes;
}

extern "C" JNIEXPORT void JNICALL Java_app_vee_LocalDecoder_release(JNIEnv*,jobject,jlong handle) {
    if(handle) whisper_free(reinterpret_cast<whisper_context*>(handle));
}
