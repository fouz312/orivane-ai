package com.orivane.ai

fun interface TokenSink {
    // Receives text as UTF-8 bytes. Return false to stop generating.
    fun onToken(bytes: ByteArray): Boolean
}

object LlamaEngine {
    init { System.loadLibrary("orivane_llama") }

    // Returns "" on success, otherwise an error message.
    external fun loadModel(path: String, nCtx: Int, nThreads: Int): String
    external fun unloadModel()
    external fun cancel()
    // Returns "" on success, otherwise an error message.
    external fun generate(prompt: String, maxTokens: Int, sink: TokenSink): String
}
