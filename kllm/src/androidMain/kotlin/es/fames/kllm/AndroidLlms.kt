package es.fames.kllm

/** Android: Gemini Nano, if the device supports it. */
class AndroidLlms : PlatformLlms {
    private val nano by lazy { GeminiNanoLlm() }

    override val engines = listOf(LlmEngine.GEMINI_NANO)

    override fun llm(engine: LlmEngine): Llm {
        require(engine == LlmEngine.GEMINI_NANO) { "$engine is not available on Android" }
        return nano
    }

    override fun label(engine: LlmEngine): String = "Gemini Nano"

    override suspend fun unavailableReason(engine: LlmEngine): String? =
        if (engine == LlmEngine.GEMINI_NANO) nano.unavailableReason() else "$engine is not available on Android"
}
