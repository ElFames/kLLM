package es.fames.kllm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeLlm(responses: List<String>) : Llm {
    val prompts = mutableListOf<String>()
    val attachments = mutableListOf<LlmAttachment?>()
    private val queue = responses.toMutableList()

    override val status: StateFlow<LlmStatus> = MutableStateFlow(LlmStatus.Ready)
    override suspend fun prepare() = Unit
    override fun reply(instructions: String, history: List<LlmMessage>, userText: String, attachment: LlmAttachment?): Flow<String> {
        prompts += userText
        attachments += attachment
        return flowOf(queue.removeAt(0))
    }
}

private class FakeCapability(override val name: String, private val result: String) : Capability {
    override val description = "fake"
    var lastArgs: String? = null
    override suspend fun invoke(argumentsJson: String): String = result.also { lastArgs = argumentsJson }
}

private fun CapabilityAwareLlm.ask(text: String, vararg caps: Capability, attachment: LlmAttachment? = null) =
    reply("instrucciones", emptyList(), text, attachment, caps.toList())

class CapabilityAwareLlmTest {

    @Test
    fun without_capabilities_the_message_passes_through() = runTest {
        val fake = FakeLlm(listOf("hola"))
        assertEquals(listOf("hola"), CapabilityAwareLlm(fake).ask("hola").toList())
        assertEquals(listOf("hola"), fake.prompts)
    }

    @Test
    fun answer_without_CALL_is_returned_as_is() = runTest {
        val fake = FakeLlm(listOf("una respuesta normal"))
        val result = CapabilityAwareLlm(fake).ask("hola", FakeCapability("guardar", "x")).toList()
        assertEquals(listOf("una respuesta normal"), result)
    }

    @Test
    fun CALL_runs_the_capability_and_asks_again_with_the_result() = runTest {
        val fake = FakeLlm(listOf("CALL:guardar_nota|{\"texto\":\"pan\"}", "Apuntado: pan"))
        val cap = FakeCapability("guardar_nota", "ok")
        val result = CapabilityAwareLlm(fake).ask("apunta pan", cap).toList()
        assertEquals(listOf("Apuntado: pan"), result)
        assertEquals("{\"texto\":\"pan\"}", cap.lastArgs)
        assertEquals(2, fake.prompts.size)
    }

    @Test
    fun attachment_is_only_sent_on_the_first_pass() = runTest {
        val fake = FakeLlm(listOf("CALL:x", "hecho"))
        val photo = LlmAttachment("/tmp/foto.jpg", "foto.jpg", LlmAttachmentKind.IMAGE)
        CapabilityAwareLlm(fake).ask("mira", FakeCapability("x", "ok"), attachment = photo).toList()
        assertEquals(photo, fake.attachments[0])
        assertNull(fake.attachments[1])
    }

    @Test
    fun unknown_capability_returns_the_model_text() = runTest {
        val fake = FakeLlm(listOf("CALL:no_existe|{}"))
        val result = CapabilityAwareLlm(fake).ask("hola", FakeCapability("otra", "x")).toList()
        assertEquals(listOf("CALL:no_existe|{}"), result)
    }

    @Test
    fun chains_several_capabilities_then_answers() = runTest {
        val fake = FakeLlm(listOf("CALL:saldo|{}", "CALL:informe|{\"mes\":\"mayo\"}", "Saldo 12 y informe listo"))
        val informe = FakeCapability("informe", "listo")
        val result = CapabilityAwareLlm(fake).ask("saldo e informe", FakeCapability("saldo", "12"), informe).toList()
        assertEquals(listOf("Saldo 12 y informe listo"), result)
        assertEquals("{\"mes\":\"mayo\"}", informe.lastArgs)
        val third = fake.prompts[2]
        assertTrue("User message: saldo e informe" in third, third)
        assertTrue("Result of \"saldo\": 12" in third && "Result of \"informe\": listo" in third, third)
    }

    @Test
    fun stops_running_capabilities_at_the_step_limit() = runTest {
        val fake = FakeLlm(listOf("CALL:x|{}", "CALL:x|{}", "CALL:x|{}"))
        var calls = 0
        val cap = object : Capability {
            override val name = "x"
            override val description = "x"
            override suspend fun invoke(argumentsJson: String) = "ok".also { calls++ }
        }
        val result = CapabilityAwareLlm(fake, maxSteps = 2).ask("hola", cap).toList()
        assertEquals(2, calls)
        assertEquals(listOf("CALL:x|{}"), result)
        assertTrue("without calling any more functions" in fake.prompts[2], fake.prompts[2])
    }

    @Test
    fun finds_CALL_after_text_or_inside_a_code_block() = runTest {
        val fake = FakeLlm(listOf("Voy a consultarlo.\n```\nCALL:saldo\n```", "12 euros"))
        val cap = FakeCapability("saldo", "12")
        assertEquals(listOf("12 euros"), CapabilityAwareLlm(fake).ask("saldo?", cap).toList())
        assertEquals("{}", cap.lastArgs)
    }

    @Test
    fun failing_capability_sends_the_error_to_the_model() = runTest {
        val fake = FakeLlm(listOf("CALL:roto|{}", "No he podido"))
        val cap = object : Capability {
            override val name = "roto"
            override val description = "x"
            override suspend fun invoke(argumentsJson: String): String = error("sin red")
        }
        assertEquals(listOf("No he podido"), CapabilityAwareLlm(fake).ask("hola", cap).toList())
        assertTrue("Error: sin red" in fake.prompts[1], fake.prompts[1])
    }

    @Test
    fun replyEvents_emits_a_step_per_capability_and_reported_steps() = runTest {
        val fake = FakeLlm(listOf("CALL:compilar|{}", "Compilado"))
        val cap = object : Capability {
            override val name = "compilar"
            override val description = "x"
            override suspend fun invoke(argumentsJson: String): String {
                reportStep("Gradle: assembleDebug")
                return "ok"
            }
        }
        val events = CapabilityAwareLlm(fake).replyEvents("i", emptyList(), "compila", null, listOf(cap)).toList()
        assertEquals(
            listOf(LlmEvent.Step("Using compilar"), LlmEvent.Step("Gradle: assembleDebug"), LlmEvent.Text("Compilado")),
            events,
        )
    }
}
