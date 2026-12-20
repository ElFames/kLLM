package es.fames.kllm

/** How much of a text file fits in the message (on-device models have a small context window). */
private const val MAX_FILE_CHARS = 6_000

/** The user's message with the content of an attached text file. */
internal fun textWithFile(text: String, name: String, content: String): String {
    val body = if (content.length > MAX_FILE_CHARS) content.take(MAX_FILE_CHARS) + "\n[…file truncated]" else content
    return "$text\n\nAttached file \"$name\":\n$body"
}

/** An old user message in the history: attachments are not sent again, only mentioned. */
internal fun historyText(message: LlmMessage): String =
    message.attachment?.let { "${message.text}\n[Attached: ${it.name}]" } ?: message.text
