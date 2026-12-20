# kLLM

**On-device system AI for Kotlin Multiplatform.** kLLM gives your shared Kotlin code one interface,
`Llm`, over the language model that already ships with the operating system: **Gemini Nano** on
Android and **Apple Intelligence** (Foundation Models) on iOS. No model to bundle or download
yourself, no server, no API key: prompts never leave the device.

On top of that it adds **tool use by text convention** (`CapabilityAwareLlm`), which works with any
`Llm`, including your own implementations.

| Platform | Model | Status |
|---|---|---|
| Android (minSdk 26) | Gemini Nano (ML Kit GenAI Prompt API / AICore) | ✅ |
| iOS (arm64, simulator) | Apple Intelligence (Foundation Models, iOS 26) | ✅ |
| JVM | none: common API only (tests, wrappers, your own `Llm`) | ✅ |

---

## Capabilities

- **One interface for both platforms**: `status` (`StateFlow<LlmStatus>`), `prepare()`,
  `release()` and `reply(...)`, which streams the accumulated answer as a `Flow<String>`.
- **System instructions, history and attachments**: pass instructions, previous messages and an
  optional image or text file. Text files are inlined (truncated to fit small context windows);
  images go to Gemini Nano, and Apple Intelligence gets a note that it can't see them.
- **Availability and download**: `LlmStatus` tells you whether the model is ready, downloadable
  (`NotInstalled`), downloading (with progress), or unavailable and why.
- **Platform discovery**: `PlatformLlms` (`AndroidLlms`, `IosLlms`) lists the engines of the current
  platform, their names and why one can't be used on this device.
- **Tool use**: `CapabilityAwareLlm` lets the model call functions your app offers (`Capability`)
  with a `CALL:<name>|<json>` line, chains several steps per message and reports progress
  (`LlmEvent.Step`), even from inside a capability (`reportStep`).

## Limitations

- **Device support is up to the OS.** Gemini Nano only runs on AICore devices (Pixel 9 and later,
  some Samsung and others). Apple Intelligence needs iOS 26 and an eligible device with it turned on.
  On anything else the `Llm` reports `LlmStatus.Error` with the reason.
- **Apple Intelligence needs a small Swift bridge.** Foundation Models has no Objective-C/C API, so
  Kotlin can't call it directly: your app implements `FoundationModelsBridge` in Swift (a ready-to-copy
  file is in [`swift/FoundationModelsBridge.swift`](swift/FoundationModelsBridge.swift)).
- **No native function calling.** Tool use is by text convention, so it is as reliable as the
  model; while capabilities are offered, the answer is not streamed word by word.
- **Stateless sessions.** Every `reply` is a new session: the history you pass is all the model sees.
- **Apple Intelligence is text only** in kLLM for now (no images).
- **Not published to Maven yet.** Build it from source (see below).

---

## Installation

kLLM is not on Maven Central yet. Either publish it to your local Maven repository:

```bash
git clone https://github.com/ElFames/kLLM.git
cd kLLM
./gradlew :kllm:publishToMavenLocal
```

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories { mavenLocal(); google(); mavenCentral() }
}

// build.gradle.kts of your shared module
commonMain.dependencies {
    implementation("es.fames:kllm:0.1.0")
}
```

Or add the repository as a Git submodule (for example in `./kLLM`) and include the module:

```kotlin
// settings.gradle.kts
include(":kllm")
project(":kllm").projectDir = file("kLLM/kllm")

// build.gradle.kts of your shared module
commonMain.dependencies {
    implementation(project(":kllm"))
}
```

### iOS setup

1. Export kLLM from your Kotlin framework so Swift sees `FoundationModelsBridge` by its plain name:

   ```kotlin
   iosTarget.binaries.framework {
       baseName = "Shared"
       export(project(":kllm"))          // or export("es.fames:kllm:0.1.0")
   }
   // and declare kLLM as api(...) instead of implementation(...) in commonMain/iosMain
   ```

2. Copy [`swift/FoundationModelsBridge.swift`](swift/FoundationModelsBridge.swift) into your app
   (change `import Shared` to your framework name).
3. Link `FoundationModels` weakly if your deployment target is below iOS 26
   (`OTHER_LDFLAGS = -weak_framework FoundationModels`).
4. Pass the bridge to Kotlin at startup, e.g. `IosLlms(bridge: AppleFoundationModels())` from a
   Kotlin function your Swift code calls.

## Usage

### 1. Get the model

```kotlin
// Android
val llm: Llm = GeminiNanoLlm()

// iOS (bridge implemented in Swift, see above)
val llm: Llm = AppleIntelligenceLlm(bridge)

// Or, from shared code, whatever this platform has:
val platform: PlatformLlms = AndroidLlms()            // IosLlms(bridge) on iOS
val engine = platform.engines.first()
platform.unavailableReason(engine)?.let { println("Can't use ${platform.label(engine)}: $it") }
val llm = platform.llm(engine)
```

### 2. Prepare it

```kotlin
llm.prepare()

llm.status.collect { status ->
    when (status) {
        LlmStatus.Ready -> showChat()
        is LlmStatus.NotInstalled -> askToDownload(status.name)   // call prepare() again to download
        is LlmStatus.Downloading -> showProgress(status.progress)
        LlmStatus.Loading -> showSpinner()
        is LlmStatus.Error -> showError(status.message)
    }
}
```

`prepareIfInstalled()` gets the model ready only if nothing has to be downloaded, which is handy at
app start.

### 3. Ask

```kotlin
val history = listOf(
    LlmMessage(LlmRole.USER, "My name is Ana."),
    LlmMessage(LlmRole.MODEL, "Nice to meet you, Ana!"),
)
llm.reply(
    instructions = "You are a friendly assistant. Answer in one short sentence.",
    history = history,
    userText = "What's my name?",
    attachment = null,  // or LlmAttachment(path, "photo.jpg", LlmAttachmentKind.IMAGE)
).collect { answerSoFar -> render(answerSoFar) }   // accumulated text, not chunks
```

### 4. Let the model use your functions

```kotlin
val saveNote = object : Capability {
    override val name = "save_note"
    override val description = "Saves a note. Arguments: {\"text\": string}"
    override suspend fun invoke(argumentsJson: String): String {
        reportStep("Writing to the notes database")   // optional progress
        notes.save(argumentsJson)
        return "saved"
    }
}

val agent = CapabilityAwareLlm(llm, maxSteps = 4)
agent.replyEvents("You help the user take notes.", emptyList(), "Note: buy bread", null, listOf(saveNote))
    .collect { event ->
        when (event) {
            is LlmEvent.Step -> showStep(event.description)   // "Using save_note {...}"
            is LlmEvent.Text -> render(event.text)
        }
    }
```

`agent.reply(..., capabilities)` gives you just the text. `CapabilityAwareLlm` is itself an `Llm`,
so it also works anywhere a plain `Llm` is expected.

### 5. Free it

```kotlin
llm.release()
```

---

## Running the tests

```bash
./gradlew :kllm:jvmTest                  # JVM
./gradlew :kllm:iosSimulatorArm64Test    # iOS simulator
./gradlew :kllm:assemble                 # Android AAR, JVM jar and iOS klibs
```

## License

Licensed under the [Apache License 2.0](LICENSE).
