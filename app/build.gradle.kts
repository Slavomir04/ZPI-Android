import java.util.Properties
import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.dokka)
}

val localProperties = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText.orNull?.let { load(it.reader()) }
}
fun localSetting(name: String): String = localProperties.getProperty(name, "")
val phaseDetectorOnly = providers.gradleProperty("phaseDetectorOnly").orNull == "true"

fun String.asBuildConfigString(): String = "\"" + replace("\\", "\\\\")
    .replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n") + "\""

kotlin {
    compilerOptions {
        optIn.add("kotlin.time.ExperimentalTime")
    }
}

android {
    namespace = "com.example.zpi_android"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.zpi_android"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = if (phaseDetectorOnly)
            "com.example.zpi_android.domain.module.modules.phase.PhaseDetectorTestRunner"
        else "androidx.test.runner.AndroidJUnitRunner"
        if (phaseDetectorOnly) {
            testInstrumentationRunnerArguments["class"] =
                "com.example.zpi_android.domain.module.modules.phase.BMI270HmmPhaseDetectorInstrumentedTest"
        }
        listOf("SUPABASE_URL", "SUPABASE_ANON_KEY", "POWERSYNC_URL").forEach { name ->
            buildConfigField("String", name, localSetting(name).asBuildConfigString())
        }
        listOf("TEST_SUPABASE_URL", "TEST_SUPABASE_ANON_KEY", "TEST_POWERSYNC_URL", "TEST_KEY")
            .forEach { name -> testInstrumentationRunnerArguments[name] = localSetting(name) }

        // Symulowane moduły GIMU – nigdy w release. W debug domyślnie włączone;
        // można wyłączyć wpisem ENABLE_SIMULATED_GIMU=false w local.properties.
        buildConfigField("boolean", "ENABLE_SIMULATED_GIMU", "false")
    }

    buildTypes {
        debug {
            val simulatorEnabled = !localSetting("ENABLE_SIMULATED_GIMU").trim().equals("false", ignoreCase = true)
            buildConfigField("boolean", "ENABLE_SIMULATED_GIMU", simulatorEnabled.toString())
        }
        release {
            proguardFiles("proguard-rules.pro")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("test").resources.srcDirs("src/sharedTest/resources", "src/main/assets")
        getByName("androidTest").assets.srcDir("src/sharedTest/resources")
    }
}

dokka {
    dokkaPublications.html {
        moduleName.set("gimu-android")
    }
    dokkaSourceSets.configureEach {
        includes.from("Module.md")
        documentedVisibilities.set(setOf(VisibilityModifier.Public))
        // Lista deklaracji bez KDoc: lokalnie ustaw true i uruchom ./gradlew :app:dokkaGeneratePublicationHtml
        // (ostrzeżenia „Undocumented” pojawią się w wyjściu zadania).
        reportUndocumented.set(false)
    }
}

dependencies {
    implementation(libs.powersync.core)
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.ktor.client.okhttp)

    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.vico.compose)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
