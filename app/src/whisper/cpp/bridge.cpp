#include <jni.h>
#include <whisper.h>
#include <vector>
#include <string>
#include <memory>
#include <algorithm>
#include <cmath>

static jobjectArray fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
    return nullptr;
}
static jstring utf8(JNIEnv* env, const std::string& value) {
    // NewStringUTF expects modified UTF-8, while Whisper emits ordinary UTF-8.
    jbyteArray bytes=env->NewByteArray(static_cast<jsize>(value.size()));
    if(!bytes)return nullptr;
    env->SetByteArrayRegion(bytes,0,static_cast<jsize>(value.size()),
        reinterpret_cast<const jbyte*>(value.data()));
    jclass cls=env->FindClass("java/lang/String");
    jmethodID ctor=env->GetMethodID(cls,"<init>","([BLjava/lang/String;)V");
    jstring encoding=env->NewStringUTF("UTF-8");
    auto result=static_cast<jstring>(env->NewObject(cls,ctor,bytes,encoding));
    env->DeleteLocalRef(bytes);env->DeleteLocalRef(encoding);env->DeleteLocalRef(cls);
    return result;
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_callinterpreter_WhisperEngine_nativeTranscribe(JNIEnv* env,jobject,jstring model,jfloatArray samples,jboolean translateToEnglish){
    if(!model || !samples)return fail(env,"Missing input");
    const jsize count=env->GetArrayLength(samples);
    if(count<=0 || count>320000)return fail(env,"Audio size invalid");
    const char* path=env->GetStringUTFChars(model,nullptr);
    if(!path)return nullptr;
    auto params=whisper_context_default_params();
    params.use_gpu=false;
    whisper_context* raw=whisper_init_from_file_with_params(path,params);
    env->ReleaseStringUTFChars(model,path);
    if(!raw)return fail(env,"Model not compatible");
    std::unique_ptr<whisper_context,decltype(&whisper_free)> ctx(raw,whisper_free);
    if(!whisper_is_multilingual(ctx.get()))return fail(env,"Use multilingual tiny/base model, not .en");
    std::vector<float> pcm(count);
    env->GetFloatArrayRegion(samples,0,count,pcm.data());
    for(float sample:pcm){if(!std::isfinite(sample))return fail(env,"Invalid sample");}
    auto config=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    config.n_threads=2;
    config.language="auto";
    config.translate=translateToEnglish==JNI_TRUE;
    config.print_progress=false;
    config.print_realtime=false;
    config.print_timestamps=false;
    config.print_special=false;
    config.no_context=true;
    const int status=whisper_full(ctx.get(),config,pcm.data(),count);
    std::fill(pcm.begin(),pcm.end(),0);
    if(status!=0)return fail(env,"Transcription failed");
    int id=whisper_full_lang_id(ctx.get());
    const char* lang=whisper_lang_str(id);
    std::string result;
    for(int i=0;i<whisper_full_n_segments(ctx.get());++i){
        const char* part=whisper_full_get_segment_text(ctx.get(),i);
        if(part)result+=part;
        if(result.size()>24000)return fail(env,"Result exceeds limit");
    }
    jclass cls=env->FindClass("java/lang/String");
    jobjectArray output=env->NewObjectArray(2,cls,nullptr);
    jstring language=utf8(env,lang?lang:"und");
    jstring text=utf8(env,result);
    env->SetObjectArrayElement(output,0,language);
    env->SetObjectArrayElement(output,1,text);
    return output;
}
