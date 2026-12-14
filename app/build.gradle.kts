import java.util.Properties
import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ScopedArtifacts
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
    id("org.jetbrains.dokka")
    jacoco
}

val coverageVersion = "0.8.16"
jacoco { toolVersion = coverageVersion }

val localProperties = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText.orNull?.let { load(it.reader()) }
}
fun localSetting(name: String): String = localProperties.getProperty(name, "")
val phaseDetectorOnly = providers.gradleProperty("phaseDetectorOnly").orNull == "true"
val imuReplayE2e = providers.gradleProperty("imuReplayE2e").orNull == "true"
val uiLatencyE2e = providers.gradleProperty("uiLatencyE2e").orNull == "true"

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
        buildConfigField("boolean", "IMU_REPLAY_E2E", "false")
        buildConfigField("boolean", "UI_LATENCY_E2E", "false")
        applicationId = "com.example.zpi_android"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = if (phaseDetectorOnly)
            "com.example.zpi_android.domain.module.modules.phase.PhaseDetectorTestRunner"
        else "com.example.zpi_android.testing.GimuTestRunner"
        if (phaseDetectorOnly) {
            testInstrumentationRunnerArguments["class"] =
                "com.example.zpi_android.domain.module.modules.phase.BMI270HmmPhaseDetectorInstrumentedTest"
        }
        listOf("SUPABASE_URL", "SUPABASE_ANON_KEY", "POWERSYNC_URL").forEach { name ->
            buildConfigField("String", name, localSetting(name).asBuildConfigString())
        }
        listOf("TEST_SUPABASE_URL", "TEST_SUPABASE_ANON_KEY", "TEST_POWERSYNC_URL", "TEST_KEY")
            .forEach { name -> testInstrumentationRunnerArguments[name] = localSetting(name) }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "IMU_REPLAY_E2E", imuReplayE2e.toString())
            buildConfigField("boolean", "UI_LATENCY_E2E", uiLatencyE2e.toString())
            enableUnitTestCoverage = true
            enableAndroidTestCoverage = true
        }
        release {
            proguardFiles("proguard-rules.pro")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    testCoverage { jacocoVersion = coverageVersion }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("debug").assets.srcDir("src/debug/assets")
        getByName("test").resources.srcDirs("src/sharedTest/resources", "src/main/assets")
        getByName("androidTest").assets.srcDir("src/sharedTest/resources")
    }
}

abstract class CollectFrontendCoverageClasses : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classJars: ListProperty<RegularFile>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classDirectories: ListProperty<Directory>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun collect() {
        fileSystem.sync {
            into(outputDirectory)
            from(classDirectories)
            classJars.get().forEach { from(archives.zipTree(it)) }
            include("com/example/zpi_android/ui/**/*.class")
            include("com/example/zpi_android/MainActivity.class", "com/example/zpi_android/MainActivity${'$'}*.class")
            exclude("**/Hilt_*.class", "**/*_Factory*.class", "**/*_MembersInjector*.class", "**/*_HiltModules*.class")
            duplicatesStrategy = DuplicatesStrategy.FAIL
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val frontendClasses = tasks.register<CollectFrontendCoverageClasses>("collectDebugFrontendCoverageClasses") {
            outputDirectory.set(layout.buildDirectory.dir("intermediates/frontendCoverage/classes"))
        }
        variant.artifacts.forScope(ScopedArtifacts.Scope.PROJECT)
            .use(frontendClasses)
            .toGet(ScopedArtifact.CLASSES, CollectFrontendCoverageClasses::classJars, CollectFrontendCoverageClasses::classDirectories)

        val unitData = layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec")
        val deviceData = fileTree(layout.buildDirectory.dir("outputs/code_coverage/debugAndroidTest/connected")) {
            include("**/*.ec")
        }
        val sources = files("src/main/java")
        val classes = frontendClasses.flatMap { it.outputDirectory }

        tasks.register<JacocoReport>("frontendUnitCoverageReport") {
            group = "verification"
            description = "Runs JVM tests and reports frontend line coverage, including untested UI classes."
            dependsOn("testDebugUnitTest")
            classDirectories.setFrom(classes)
            sourceDirectories.setFrom(sources)
            executionData.setFrom(unitData)
            reports {
                html.required.set(true)
                xml.required.set(true)
                html.outputLocation.set(layout.buildDirectory.dir("reports/frontendCoverage/unit/html"))
                xml.outputLocation.set(layout.buildDirectory.file("reports/frontendCoverage/unit/coverage.xml"))
            }
        }

        val combinedReport = tasks.register<JacocoReport>("frontendCoverageReport") {
            group = "verification"
            description = "Runs JVM and connected Android tests and merges frontend coverage."
            dependsOn("testDebugUnitTest", "connectedDebugAndroidTest")
            classDirectories.setFrom(classes)
            sourceDirectories.setFrom(sources)
            executionData.setFrom(unitData, deviceData)
            doFirst {
                check(executionData.files.any { it.extension == "ec" && it.isFile }) {
                    "Missing Android coverage data. Run connectedDebugAndroidTest on a device with coverage enabled."
                }
            }
            reports {
                html.required.set(true)
                xml.required.set(true)
                html.outputLocation.set(layout.buildDirectory.dir("reports/frontendCoverage/combined/html"))
                xml.outputLocation.set(layout.buildDirectory.file("reports/frontendCoverage/combined/coverage.xml"))
            }
        }

        tasks.register<JacocoCoverageVerification>("verifyFrontendCoverage") {
            group = "verification"
            description = "Runs the combined frontend report and requires at least 90% line coverage."
            dependsOn(combinedReport)
            classDirectories.setFrom(classes)
            sourceDirectories.setFrom(sources)
            executionData.setFrom(unitData, deviceData)
            violationRules {
                rule {
                    limit {
                        counter = "LINE"
                        value = "COVEREDRATIO"
                        minimum = "0.90".toBigDecimal()
                    }
                }
            }
        }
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
    implementation(libs.onnxruntime.android)
    implementation(libs.vico.compose)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.testing)
    androidTestImplementation(libs.mockk.android)
    kspAndroidTest(libs.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
