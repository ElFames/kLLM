plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    `maven-publish`
}

/*
 * kLLM: on-device system AI behind one interface (es.fames.kllm.Llm).
 * Android: Gemini Nano (ML Kit GenAI / AICore). iOS: Apple Intelligence (Foundation Models, through a
 * small Swift bridge the app provides). Plus text-convention tool use (CapabilityAwareLlm), which
 * works with any Llm. JVM: only the common API (no system model), handy for tests and wrappers.
 */
kotlin {
    jvm()

    androidLibrary {
        namespace = "es.fames.kllm"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            // Gemini Nano (the Android system model, through AICore).
            implementation(libs.mlkit.genai.prompt)
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("kLLM")
            description.set("Kotlin Multiplatform access to on-device system AI: Gemini Nano on Android and Apple Intelligence on iOS")
            url.set("https://github.com/ElFames/kLLM")
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
            }
        }
    }
}
