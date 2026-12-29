package dev.codex.dexmirror.shizuku

import android.os.Process
import androidx.annotation.Keep
import dev.codex.dexmirror.IShizukuMirrorService

/**
 * Minimal UserService bootstrap for the Shizuku mirror path.
 * The video capture/codec server will be added after this IPC path is verified
 * on the target Samsung device.
 */
@Keep
class ShizukuMirrorUserService : IShizukuMirrorService.Stub() {
    override fun destroy() {
        System.exit(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun stop() {
        System.exit(0)
    }
}

