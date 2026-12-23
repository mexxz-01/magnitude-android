package dev.magnitude.android.nativebridge

object NativeHardwareProbe {
    init {
        System.loadLibrary("magnitude_native")
    }

    external fun probeHardwareJson(): String
}
