package com.nativemorph.engine

object NativeBridge {
    init {
        System.loadLibrary("nativemorph")
    }

    interface Progress {
        fun onProgress(stage: String, pct: Int, msg: String)
    }

    external fun importGame(
        srcPath: String,
        workDir: String,
        optsJson: String,
        cb: Progress,
    ): String

    external fun repairGame(
        pckPath: String,
        workDir: String,
        optsJson: String,
        cb: Progress,
    ): String

    external fun coreVersion(): String
}
