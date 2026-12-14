#include <jni.h>
#include <string>
#include <android/log.h>
#include "bergamot-translator/src/translator/service.h"
#include "bergamot-translator/src/translator/translation_model.h"

#define LOG_TAG "BergamotJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jlong JNICALL
Java_com_aegis_app_translate_BergamotTranslator_initEngine(
    JNIEnv *env,
    jobject thiz,
    jbyteArray model_data) {

    LOGI("Initializing Bergamot Translation Engine...");

    // Copy the encrypted model data from the JVM heap into native memory
    jsize len = env->GetArrayLength(model_data);
    jbyte* bytes = env->GetByteArrayElements(model_data, nullptr);

    std::string model_str(reinterpret_cast<char*>(bytes), len);
    env->ReleaseByteArrayElements(model_data, bytes, JNI_ABORT);

    try {
        // Construct the model configuration using the raw bytes loaded from SQLCipher
        auto config = std::make_shared<marian::Options>();
        auto model = new bergamot::TranslationModel(model_str, config);
        LOGI("Bergamot Translation Engine successfully loaded.");
        return reinterpret_cast<jlong>(model);
    } catch (const std::exception& e) {
        LOGE("Failed to initialize Bergamot engine: %s", e.what());
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aegis_app_translate_BergamotTranslator_translateText(
    JNIEnv *env,
    jobject thiz,
    jlong engine_ptr,
    jstring text) {

    if (engine_ptr == 0) {
        LOGE("Null engine pointer passed to translateText");
        return nullptr;
    }

    const char *raw_text = env->GetStringUTFChars(text, nullptr);

    try {
        auto* model = reinterpret_cast<bergamot::TranslationModel*>(engine_ptr);

        // Spin up a temporary service for this translation request
        // In a heavily optimized production setup, the Service would be
        // instantiated once in initEngine, but this is a solid starting point.
        bergamot::Service service(bergamot::ServiceConfig{});

        // Execute the translation
        std::future<bergamot::Response> future_response = service.translate(model, std::string(raw_text));
        bergamot::Response response = future_response.get();
        std::string translated = response.target.text;

        env->ReleaseStringUTFChars(text, raw_text);
        return env->NewStringUTF(translated.c_str());

    } catch (const std::exception& e) {
        LOGE("Translation failed: %s", e.what());
        env->ReleaseStringUTFChars(text, raw_text);
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_aegis_app_translate_BergamotTranslator_freeEngine(
    JNIEnv *env,
    jobject thiz,
    jlong engine_ptr) {

    if (engine_ptr != 0) {
        LOGI("Freeing Bergamot Engine memory...");
        auto* model = reinterpret_cast<bergamot::TranslationModel*>(engine_ptr);
        delete model;
    }
}
