#include <errno.h>
#include <jni.h>
#include <stdint.h>
#include <sys/mman.h>
#include <unistd.h>

/**
 * MappedByteBuffer (DirectByteBuffer) に対して Linux madvise() を発行する最小 JNI ラッパ。
 * mode: 0 = MADV_RANDOM (先読み 128KB -> 4KB 抑制), 1 = MADV_DONTNEED (クリーンページ即時解放)
 * 戻り値: 0 = 成功, 負値 = -errno (または -EINVAL)
 */
JNIEXPORT jint JNICALL
Java_net_pakutoma_jasmine_converter_jasmine_1conversion_JasmineConversionNativeMadvise_nativeMadvise(
    JNIEnv* env,
    jclass clazz,
    jobject directBuffer,
    jint mode
) {
    (void)clazz;
    if (directBuffer == NULL) return -EINVAL;
    void* addr = (*env)->GetDirectBufferAddress(env, directBuffer);
    jlong cap = (*env)->GetDirectBufferCapacity(env, directBuffer);
    if (addr == NULL || cap <= 0) return -EINVAL;

    int advice;
    if (mode == 0) {
        advice = MADV_RANDOM;
    } else if (mode == 1) {
        advice = MADV_DONTNEED;
    } else {
        return -EINVAL;
    }

    long pageSize = sysconf(_SC_PAGESIZE);
    if (pageSize <= 0) pageSize = 4096;
    uintptr_t rawAddr = (uintptr_t)addr;
    uintptr_t alignedAddr = rawAddr & ~((uintptr_t)pageSize - 1);
    size_t alignedLen = (size_t)cap + (size_t)(rawAddr - alignedAddr);

    if (madvise((void*)alignedAddr, alignedLen, advice) == 0) {
        return 0;
    }
    return -errno;
}
