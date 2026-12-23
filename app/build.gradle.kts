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
        versionCode = 4
        versionName = "1.0.0-qa"
    }
    buildFeatures { viewBinding = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo {
                include = false
            }
            // QA only: never use the debug certificate for public distribution.
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }
    packaging {
        resources {
            excludes += setOf("META-INF/*.version", "kotlin/**")
        }
    }
    lint {
        warningsAsErrors = true
        abortOnError = true
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// Resolve actual versions, including transitives, tagged by dependency graph scope.
tasks.register("exportAuditDependencies") {
    val output = rootProject.layout.projectDirectory.file("qa-output/dependencies.txt")
    outputs.file(output)
    outputs.upToDateWhen { false }
    doLast {
        val scopedGraphs = listOf(
            "RUNTIME" to configurations.getByName("releaseRuntimeClasspath"),
            "RUNTIME" to configurations.getByName("releaseCompileClasspath"),
            "TEST" to configurations.getByName("debugUnitTestRuntimeClasspath"),
            "BUILDSCRIPT" to rootProject.buildscript.configurations.getByName("classpath"),
            "BUILDSCRIPT" to buildscript.configurations.getByName("classpath")
        )
        val scopeOrder = listOf("RUNTIME", "TEST", "BUILDSCRIPT")
        val byCoordinate = sortedMapOf<String, MutableSet<String>>()
        for ((scope, graph) in scopedGraphs) {
            val result = graph.incoming.resolutionResult
            val unresolved = result.allDependencies.filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) { "Unresolved dependency graph: ${graph.name}: $unresolved" }
            for (component in result.allComponents) {
                val id = component.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier ?: continue
                val coord = "${id.group}:${id.module}:${id.version}"
                byCoordinate.getOrPut(coord) { mutableSetOf() }.add(scope)
            }
        }
        check(byCoordinate.isNotEmpty()) { "Dependency inventory unexpectedly empty" }
        val lines = byCoordinate.entries.map { (coord, scopes) ->
            val ordered = scopeOrder.filter { it in scopes }.joinToString(",")
            "$ordered\t$coord"
        }
        output.asFile.parentFile.mkdirs()
        output.asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
