package es.fames.kllm

import android.graphics.BitmapFactory
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Content
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.SystemInstruction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Gemini Nano, the Android system model (AICore, through ML Kit GenAI Prompt API). Only on supported
 * devices (Pixel 9 and later, some Samsung…). The system downloads and updates it; the app only asks.
 *
 * When the model is downloadable, the first [prepare] reports [LlmStatus.NotInstalled] (so the app can
 * ask the user); calling [prepare] again starts the download.
 */
class GeminiNanoLlm : Llm {
    private val lock = Mutex()
    private var model: GenerativeModel? = null

    private val _status = MutableStateFlow<LlmStatus>(LlmStatus.Loading)
    override val status: StateFlow<LlmStatus> = _status.asStateFlow()

    private fun client(): GenerativeModel = model ?: Generation.getClient().also { model = it }

    /** null if this device can use it; otherwise, why not. */
    suspend fun unavailableReason(): String? = runCatching { client().checkStatus() }.fold(
        onSuccess = { if (it == FeatureStatus.UNAVAILABLE) NOT_SUPPORTED else null },
        onFailure = { NOT_SUPPORTED },
    )

    override suspend fun prepare() = lock.withLock {
        try {
            when (client().checkStatus()) {
                FeatureStatus.AVAILABLE -> _status.value = LlmStatus.Ready
                FeatureStatus.UNAVAILABLE -> _status.value = LlmStatus.Error(NOT_SUPPORTED)
                // Downloadable: the first time it is reported; on the next prepare(), it is downloaded.
                FeatureStatus.DOWNLOADABLE -> if (_status.value is LlmStatus.NotInstalled) download()
                    else _status.value = LlmStatus.NotInstalled(0, "Gemini Nano")
                else -> download()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _status.value = LlmStatus.Error(e.message ?: "Gemini Nano is not available")
        }
    }

    private suspend fun download() {
        var total = 0L
        _status.value = LlmStatus.Downloading(0f)
        client().download().collect { step ->
            when (step) {
                is DownloadStatus.DownloadStarted -> total = step.bytesToDownload
                is DownloadStatus.DownloadProgress -> if (total > 0) _status.value = LlmStatus.Downloading((step.totalBytesDownloaded.toFloat() / total).coerceIn(0f, 1f))
                is DownloadStatus.DownloadCompleted -> _status.value = LlmStatus.Ready
                is DownloadStatus.DownloadFailed -> throw step.e
                else -> Unit
            }
        }
    }

    override suspend fun release() = lock.withLock {
        model?.close()
        model = null
        _status.value = LlmStatus.Loading
    }

    override fun reply(instructions: String, history: List<LlmMessage>, userText: String, attachment: LlmAttachment?): Flow<String> = flow {
        val contents = history.map { message ->
            Content.builder()
                .role(if (message.role == LlmRole.USER) Content.Role.USER else Content.Role.MODEL)
                .text(if (message.role == LlmRole.USER) historyText(message) else message.text)
                .build()
        } + userContent(userText, attachment)
        val request = GenerateContentRequest.Builder(contents).apply {
            systemInstruction = SystemInstruction(instructions)
            temperature = 0.8f
            topK = 40
        }.build()
        var answer = ""
        client().generateContentStream(request).collect { response ->
            val text = response.candidates.firstOrNull()?.text.orEmpty()
            // Each chunk carries the new text; in case some version sends the whole text, avoid duplicating it.
            answer = if (text.startsWith(answer) && answer.isNotEmpty()) text else answer + text
            emit(answer)
        }
    }

    private fun userContent(text: String, attachment: LlmAttachment?): Content {
        val builder = Content.builder().role(Content.Role.USER)
        when (attachment?.kind) {
            LlmAttachmentKind.IMAGE -> BitmapFactory.decodeFile(attachment.path)?.let { builder.image(it) }
            LlmAttachmentKind.TEXT -> return builder.text(textWithFile(text, attachment.name, runCatching { File(attachment.path).readText() }.getOrDefault(""))).build()
            null -> Unit
        }
        return builder.text(text).build()
    }

    private companion object {
        const val NOT_SUPPORTED = "This device does not support Gemini Nano"
    }
}
