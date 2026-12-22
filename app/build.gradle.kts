plugins {
    id("com.android.application")
}
android {
    namespace = "com.cisey.alarm"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.cisey.alarm.qa"
        minSdk = 23
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-qa"
    }
    buildFeatures { viewBinding = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // QA only: never use the debug certificate for public distribution.
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// Resolve actual versions, including transitives; tests do not enter the APK.
tasks.register("exportAuditDependencies") {
    val output = rootProject.layout.projectDirectory.file("qa-output/dependencies.txt")
    outputs.file(output)
    outputs.upToDateWhen { false }
    doLast {
        val graphs = listOf(
            configurations.getByName("releaseRuntimeClasspath"),
            configurations.getByName("releaseUnitTestRuntimeClasspath"),
            rootProject.buildscript.configurations.getByName("classpath")
        )
        val coordinates = graphs.flatMap { graph ->
            val result = graph.incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) { "Unresolved dependency graph: ${graph.name}: $unresolved" }
            result.allComponents.mapNotNull { c ->
                val id = c.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier
                id?.let { "${it.group}:${it.module}:${it.version}" }
            }
        }.distinct().sorted()
        check(coordinates.isNotEmpty()) { "Dependency inventory unexpectedly empty" }
        output.asFile.parentFile.mkdirs()
        output.asFile.writeText(coordinates.joinToString("\n", postfix = "\n"))
    }
}
