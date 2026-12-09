package com.kostebek.dpi.net

interface NativeCallback {
    fun protectSocket(fd: Int): Boolean
    fun resolveDoh(query: ByteArray, providerUrl: String): ByteArray?
}

object NativeBridge {
    init {
        System.loadLibrary("dpi_core")
    }

    external fun nativeStart(
        tunFd: Int,
        configJson: String,
        networkType: Int,
        callback: NativeCallback
    ): Boolean

    external fun nativeStop()

    external fun nativeUpdateConfig(configJson: String, networkType: Int)

    external fun nativeOnNetworkChanged(configJson: String, networkType: Int)

    external fun nativeGetStatsJson(): String

    external fun nativeRunDiagnostics(
        targetsJson: String,
        configJson: String,
        callback: NativeCallback
    ): String

    external fun nativeAutoTune(
        configJson: String,
        callback: NativeCallback
    ): String
}
