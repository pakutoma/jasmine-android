package net.pakutoma.jasmine.converter.jasmine_conversion

import java.nio.ByteBuffer

/**
 * MappedByteBuffer への madvise(MADV_RANDOM / MADV_DONTNEED) 最小 JNI ラッパ。
 * ホスト JVM テスト等、ネイティブライブラリ未配置環境では安全に no-op へフォールバックする。
 */
internal object JasmineConversionNativeMadvise {
    private const val MODE_RANDOM = 0
    private const val MODE_DONTNEED = 1

    val available: Boolean = try {
        System.loadLibrary("kkc_madvise")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeMadvise(directBuffer: ByteBuffer, mode: Int): Int

    fun madviseRandom(buf: ByteBuffer): Boolean {
        if (!available || !buf.isDirect) return false
        return try {
            nativeMadvise(buf, MODE_RANDOM) == 0
        } catch (_: Throwable) {
            false
        }
    }

    fun madviseDontNeed(buf: ByteBuffer): Boolean {
        if (!available || !buf.isDirect) return false
        return try {
            nativeMadvise(buf, MODE_DONTNEED) == 0
        } catch (_: Throwable) {
            false
        }
    }
}
