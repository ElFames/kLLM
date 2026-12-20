package es.fames.kllm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * An on-device language model: Gemini Nano on Android ([GeminiNanoLlm]) or Apple Intelligence on iOS
 * ([AppleIntelligenceLlm]). It knows nothing about your app: it takes instructions, history and a
 * message, and answers.
 */
interface Llm {
    val status: StateFlow<LlmStatus>

    /** Downloads the model if the system needs to and gets it ready. Safe to call more than once. */
    suspend fun prepare()

    /** Like [prepare], but never downloads anything: only gets ready if the model is already there. */
    suspend fun prepareIfInstalled() {
        if (status.value !is LlmStatus.NotInstalled) prepare()
    }

    /** Frees the model (for example when switching engines). [prepare] loads it again. */
    suspend fun release() {}

    /**
     * Answer to [userText] (with its [attachment], if any) given the system [instructions] and the
     * previous [history]. Emits the ACCUMULATED text as it is generated; the last value is the full
     * answer (not loose chunks, so a UI only has to render the latest value).
     */
    fun reply(instructions: String, history: List<LlmMessage>, userText: String, attachment: LlmAttachment? = null): Flow<String>
}

/** Where the model is at. */
sealed interface LlmStatus {
    /** The model [name] is not on the device yet and must be downloaded ([sizeBytes] approx.; 0 if unknown). */
    data class NotInstalled(val sizeBytes: Long, val name: String) : LlmStatus
    /** Downloading: [progress] from 0 to 1. */
    data class Downloading(val progress: Float) : LlmStatus
    /** Checking availability or loading the model. */
    data object Loading : LlmStatus
    data object Ready : LlmStatus
    data class Error(val message: String) : LlmStatus
}

enum class LlmRole { USER, MODEL }

/** A previous message in the conversation. Its [attachment] is not sent again, only mentioned. */
data class LlmMessage(val role: LlmRole, val text: String, val attachment: LlmAttachment? = null)

enum class LlmAttachmentKind { IMAGE, TEXT }

/** A local file: images are shown to the model (if it can see); for text files, their content is inlined. */
data class LlmAttachment(val path: String, val name: String, val kind: LlmAttachmentKind)
