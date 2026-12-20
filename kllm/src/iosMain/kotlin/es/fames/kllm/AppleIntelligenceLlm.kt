package es.fames.kllm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Apple Intelligence (Foundation Models). Its API only exists in Swift, so the app implements this
 * small bridge (see `swift/FoundationModelsBridge.swift` in the kLLM repo) and passes it to
 * [AppleIntelligenceLlm] or [IosLlms].
 */
interface FoundationModelsBridge {
    /** null if it can be used; otherwise, why not (device not eligible, disabled in Settings…). */
    fun unavailableReason(): String?

    /** Answers [prompt] following [instructions]: [onPartial] gets the accumulated text; [onDone], the error or null. */
    fun respond(instructions: String, prompt: String, onPartial: (String) -> Unit, onDone: (String?) -> Unit)

    fun cancel()
}

/** Apple Intelligence as an [Llm] (text only: it cannot see images). [bridge] null means unsupported. */
class AppleIntelligenceLlm(private val bridge: FoundationModelsBridge?) : Llm {
    private val lock = Mutex()
    private val _status = MutableStateFlow<LlmStatus>(LlmStatus.Loading)
    override val status: StateFlow<LlmStatus> = _status.asStateFlow()

    fun unavailableReason(): String? = bridge?.unavailableReason() ?: NOT_SUPPORTED

    override suspend fun prepare() {
        _status.value = unavailableReason()?.let { LlmStatus.Error(it) } ?: LlmStatus.Ready
    }

    override suspend fun release() {
        bridge?.cancel()
        _status.value = LlmStatus.Loading
    }

    override fun reply(instructions: String, history: List<LlmMessage>, userText: String, attachment: LlmAttachment?): Flow<String> = flow {
        val apple = bridge ?: error(NOT_SUPPORTED)
        lock.withLock {
            // Foundation Models keeps the conversation in its session; here every answer is a new
            // session, so the history goes inside the prompt.
            val prompt = buildString {
                if (history.isNotEmpty()) {
                    append("Conversation so far:\n")
                    history.forEach { append(if (it.role == LlmRole.USER) "User: " else "You: ").append(historyText(it)).append('\n') }
                    append("\nNow the user says:\n")
                }
                append(
                    when (attachment?.kind) {
                        LlmAttachmentKind.TEXT -> textWithFile(userText, attachment.name, readTextFile(attachment.path))
                        LlmAttachmentKind.IMAGE -> "$userText\n[The user attached an image (${attachment.name}), but this model cannot see images]"
                        null -> userText
                    },
                )
            }
            val partials = Channel<String>(Channel.CONFLATED)
            val done = CompletableDeferred<String?>()
            apple.respond(instructions, prompt, { partials.trySend(it) }, { done.complete(it); partials.close() })
            try {
                for (text in partials) emit(text)
                done.await()?.let { error("Apple Intelligence: $it") }
            } finally {
                if (!done.isCompleted) apple.cancel()
            }
        }
    }

    private companion object {
        const val NOT_SUPPORTED = "Apple Intelligence needs iOS 26 and a supported device"
    }
}
