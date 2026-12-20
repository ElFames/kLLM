package es.fames.kllm

/** The on-device system models kLLM knows about. Which ones exist on each platform: [PlatformLlms.engines]. */
enum class LlmEngine { GEMINI_NANO, APPLE_INTELLIGENCE }

/**
 * The system models of the current platform ([AndroidLlms]: Gemini Nano; [IosLlms]: Apple
 * Intelligence), so an app can list them, show why one is unavailable and pick one.
 */
interface PlatformLlms {
    /** The engines of this platform; the first one is the default. */
    val engines: List<LlmEngine>

    fun llm(engine: LlmEngine): Llm

    /** Human-readable name of the engine ("Gemini Nano", "Apple Intelligence"). */
    fun label(engine: LlmEngine): String

    /** null if it can be used on this device; otherwise, why not. */
    suspend fun unavailableReason(engine: LlmEngine): String?
}
