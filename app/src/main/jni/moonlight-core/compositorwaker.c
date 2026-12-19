#include <dlfcn.h>
#include <stddef.h>
#include <stdint.h>

#include <jni.h>

// ASurfaceTransaction requires API 29, so it can't be linked directly
typedef struct ASurfaceTransaction ASurfaceTransaction;

static ASurfaceTransaction* (*transactionCreate)(void);
static void (*transactionDelete)(ASurfaceTransaction*);
static void (*transactionApply)(ASurfaceTransaction*);
static void (*transactionSetDesiredPresentTime)(ASurfaceTransaction*, int64_t);

JNIEXPORT jboolean JNICALL
Java_com_limelight_binding_video_CompositorWaker_loadTransactionApi(JNIEnv *env, jclass clazz) {
    void* libandroid = dlopen("libandroid.so", RTLD_NOW);
    if (libandroid == NULL) {
        return JNI_FALSE;
    }

    transactionCreate = dlsym(libandroid, "ASurfaceTransaction_create");
    transactionDelete = dlsym(libandroid, "ASurfaceTransaction_delete");
    transactionApply = dlsym(libandroid, "ASurfaceTransaction_apply");
    transactionSetDesiredPresentTime = dlsym(libandroid, "ASurfaceTransaction_setDesiredPresentTime");

    return transactionCreate != NULL && transactionDelete != NULL &&
           transactionApply != NULL && transactionSetDesiredPresentTime != NULL;
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_CompositorWaker_applyEmptyTransaction(JNIEnv *env, jclass clazz, jlong desiredPresentTimeNs) {
    ASurfaceTransaction* transaction = transactionCreate();
    transactionSetDesiredPresentTime(transaction, desiredPresentTimeNs);
    transactionApply(transaction);
    transactionDelete(transaction);
}
