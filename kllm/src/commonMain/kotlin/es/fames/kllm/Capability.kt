package es.fames.kllm

import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * A function your app offers to the model: a name and a description (the model reads them to decide
 * whether to use it) and what runs when it asks for it. Arguments and result are JSON strings, so
 * kLLM is not tied to your app's classes. None of the system models has native function calling
 * usable here, so they are offered by text convention through [CapabilityAwareLlm].
 */
interface Capability {
    val name: String
    val description: String
    suspend fun invoke(argumentsJson: String): String
}

/**
 * What happens while the model works ([CapabilityAwareLlm.replyEvents]):
 * - [Step]: a step in progress, as a readable sentence ("Using save_note").
 * - [Text]: the answer text, FULL up to that moment (same contract as [Llm.reply]).
 */
sealed interface LlmEvent {
    data class Step(val description: String) : LlmEvent
    data class Text(val text: String) : LlmEvent
}

/**
 * How to report a step from inside [Capability.invoke], which only returns its result.
 * [CapabilityAwareLlm] puts it in the coroutine context and [reportStep] uses it if present.
 */
class StepReporter(val report: suspend (description: String) -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<StepReporter>
}

/** Reports a step to whoever is listening (does nothing if nobody is). */
suspend fun reportStep(description: String) {
    currentCoroutineContext()[StepReporter]?.report?.invoke(description)
}
