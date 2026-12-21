import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone

plugins {
    alias(libs.plugins.errorprone) apply false
    alias(libs.plugins.spotless) apply false
}

val libsCatalog = libs

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "net.ltgt.errorprone")
    apply(plugin = "com.diffplug.spotless")

    extensions.configure<JavaPluginExtension> {
        toolchain { languageVersion = JavaLanguageVersion.of(21) }
    }

    dependencies {
        "errorprone"(libsCatalog.error.prone)
        "errorprone"(libsCatalog.nullaway)
        "compileOnlyApi"(libsCatalog.jspecify)
        "testImplementation"(libsCatalog.junit)
        "testImplementation"(libsCatalog.jqwik)
        "testRuntimeOnly"(libsCatalog.junit.launcher)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release = 17
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-Werror"))
        options.errorprone {
            disableWarningsInGeneratedCode = true
            check("NullAway", CheckSeverity.ERROR)
            option("NullAway:AnnotatedPackages", "cz.cuni.mff.d3s.autodebugger")
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging { events("failed", "skipped") }
    }

    extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        java { googleJavaFormat("1.25.2") }
    }
}
