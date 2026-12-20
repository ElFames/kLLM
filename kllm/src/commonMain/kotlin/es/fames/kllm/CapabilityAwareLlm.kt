package es.fames.kllm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Wraps any [Llm] so it can use [Capability]s by text convention. When the model wants to use one,
 * it answers with a single line `CALL:<name>|<json arguments>`; anything else is the answer to the user.
 *
 * Multiple steps: after running a capability, its result is passed back and the model may ask for
 * another one, up to [maxSteps] per message; at the limit it is told to answer right away. System
 * models do not keep the conversation between calls, so every step carries the capabilities, the
 * message and what has been done so far.
 *
 * With capabilities involved nothing is emitted until it is known whether the answer is a `CALL`
 * (the user never sees `CALL:...`): word-by-word streaming is lost, only in that case.
 */
class CapabilityAwareLlm(
    private val llm: Llm,
    private val maxSteps: Int = 4,
) : Llm by llm {

    override fun reply(instructions: String, history: List<LlmMessage>, userText: String, attachment: LlmAttachment?): Flow<String> =
        reply(instructions, history, userText, attachment, emptyList())

    fun reply(
        instructions: String,
        history: List<LlmMessage>,
        userText: String,
        attachment: LlmAttachment?,
        capabilities: List<Capability>,
    ): Flow<String> = replyEvents(instructions, history, userText, attachment, capabilities)
        .filterIsInstance<LlmEvent.Text>()
        .map { it.text }

    /** Like [reply], plus one [LlmEvent.Step] per capability used and any the capability reports itself. */
    fun replyEvents(
        instructions: String,
        history: List<LlmMessage>,
        userText: String,
        attachment: LlmAttachment?,
        capabilities: List<Capability>,
    ): Flow<LlmEvent> = channelFlow {
        if (capabilities.isEmpty()) {
            llm.reply(instructions, history, userText, attachment).collect { send(LlmEvent.Text(it)) }
            return@channelFlow
        }

        val done = mutableListOf<String>()
        var file = attachment
        val reporter = StepReporter { send(LlmEvent.Step(it)) }

        while (true) {
            var lastText = ""
            llm.reply(instructions, history, fullPrompt(userText, capabilities, done, maxSteps - done.size), file).collect { lastText = it }
            file = null

            val call = parseCall(lastText)
            val capability = call?.let { c -> capabilities.firstOrNull { it.name == c.name } }
            if (call == null || capability == null || done.size >= maxSteps) {
                // Not a CALL, unknown capability, or no steps left: return the text as is, never lose it.
                send(LlmEvent.Text(lastText))
                return@channelFlow
            }

            send(LlmEvent.Step(if (call.argumentsJson == "{}") "Using ${call.name}" else "Using ${call.name} ${call.argumentsJson}"))
            val result = runCatching { withContext(reporter) { capability.invoke(call.argumentsJson) } }
                .getOrElse { "Error: ${it.message}" }
            done += "Result of \"${call.name}\": $result"
        }
    }

    private fun nextStepInstruction(stepsLeft: Int): String =
        if (stepsLeft > 0) "If you need another function, answer only with another CALL line. Otherwise, answer the user now using these results."
        else "Answer the user now using these results, without calling any more functions."

    /** Capabilities + user message + what has been done so far. */
    private fun fullPrompt(userText: String, capabilities: List<Capability>, done: List<String>, stepsLeft: Int): String = buildString {
        appendLine("You have these functions available, and you can also answer directly:")
        appendLine(capabilities.joinToString("\n") { "- ${it.name}: ${it.description}" })
        appendLine()
        appendLine("If you need to use one, answer EXACTLY with a single line and nothing else:")
        appendLine("CALL:<name>|<arguments as json>")
        appendLine("Otherwise, answer the user directly, in the user's language.")
        appendLine()
        append("User message: ").append(userText)
        if (done.isNotEmpty()) {
            appendLine()
            appendLine()
            appendLine("Functions you have already used for this message:")
            done.forEach { appendLine(it) }
            appendLine()
            append(nextStepInstruction(stepsLeft))
        }
    }

    private data class Call(val name: String, val argumentsJson: String)

    /** The first line starting with `CALL:`, even with text before it or inside a code block. */
    private fun parseCall(text: String): Call? {
        val line = text.lineSequence().map { it.trim().trim('`').trim() }.firstOrNull { it.startsWith("CALL:") } ?: return null
        val body = line.removePrefix("CALL:")
        val separator = body.indexOf('|')
        if (separator == -1) return Call(body.trim(), "{}").takeIf { it.name.isNotEmpty() }
        return Call(body.substring(0, separator).trim(), body.substring(separator + 1).trim().ifEmpty { "{}" })
    }
}
