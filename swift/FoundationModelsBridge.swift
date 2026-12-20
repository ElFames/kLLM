// Sample Swift implementation of kLLM's FoundationModelsBridge (Apple Intelligence).
// Copy it into your iOS app. Replace `Shared` with the name of your Kotlin framework, and export
// kLLM from it (`export(project(":kllm"))` or `export("es.fames:kllm:<version>")` in the framework
// block) so the protocol keeps its plain name.
import Foundation
import Shared
#if canImport(FoundationModels)
import FoundationModels
#endif

final class AppleFoundationModels: NSObject, FoundationModelsBridge {
    private var task: Task<Void, Never>?

    func unavailableReason() -> String? {
        #if canImport(FoundationModels)
        if #available(iOS 26.0, *) {
            switch SystemLanguageModel.default.availability {
            case .available:
                return nil
            case .unavailable(.deviceNotEligible):
                return "This device does not support Apple Intelligence"
            case .unavailable(.appleIntelligenceNotEnabled):
                return "Turn on Apple Intelligence in Settings"
            case .unavailable(.modelNotReady):
                return "Apple Intelligence is getting ready: try again later"
            case .unavailable:
                return "Apple Intelligence is not available"
            }
        }
        #endif
        return "Apple Intelligence needs iOS 26"
    }

    func respond(instructions: String, prompt: String, onPartial: @escaping (String) -> Void, onDone: @escaping (String?) -> Void) {
        #if canImport(FoundationModels)
        if #available(iOS 26.0, *) {
            task?.cancel()
            task = Task {
                do {
                    let session = LanguageModelSession(instructions: instructions)
                    for try await partial in session.streamResponse(to: prompt) {
                        onPartial(partial.content)
                    }
                    onDone(nil)
                } catch is CancellationError {
                    onDone(nil)
                } catch {
                    onDone(error.localizedDescription)
                }
            }
            return
        }
        #endif
        onDone("Apple Intelligence needs iOS 26")
    }

    func cancel() {
        task?.cancel()
        task = nil
    }
}
