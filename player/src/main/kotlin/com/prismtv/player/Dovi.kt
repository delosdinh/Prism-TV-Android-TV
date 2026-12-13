package com.prismtv.player

import java.nio.ByteBuffer

/**
 * Prism TV's Dolby Vision library (native/dovi: libdovi, MIT), built by CI for each processor. Missing (a build
 * without it), nothing is converted and profile 7 plays as before.
 */
internal object Dovi {
    val ready: Boolean = runCatching { System.loadLibrary("prismdovi") }.isSuccess

    /**
     * Rewrites the access unit at [offset] ([length] bytes) of a direct [buffer] in place: the RPU as profile 8.1, the
     * enhancement layer left out ([dropEnhancement]). Returns its new length, or -1 when it is left as it is.
     */
    @JvmStatic external fun rewrite(buffer: ByteBuffer, offset: Int, length: Int, dropEnhancement: Boolean): Int
}
