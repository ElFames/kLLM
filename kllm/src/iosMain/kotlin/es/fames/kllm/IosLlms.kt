package es.fames.kllm

/** iOS: Apple Intelligence, if the device supports it. [bridge] is the app's Swift implementation (null: unsupported). */
class IosLlms(bridge: FoundationModelsBridge?) : PlatformLlms {
    private val apple = AppleIntelligenceLlm(bridge)

    override val engines = listOf(LlmEngine.APPLE_INTELLIGENCE)

    override fun llm(engine: LlmEngine): Llm {
        require(engine == LlmEngine.APPLE_INTELLIGENCE) { "$engine is not available on iOS" }
        return apple
    }

    override fun label(engine: LlmEngine): String = "Apple Intelligence"

    override suspend fun unavailableReason(engine: LlmEngine): String? =
        if (engine == LlmEngine.APPLE_INTELLIGENCE) apple.unavailableReason() else "$engine is not available on iOS"
}
