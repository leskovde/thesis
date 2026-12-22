import java.security.MessageDigest
import java.util.HexFormat

description = "Realistic target applications with seeded bugs, and a harness that runs them."

// targets: the applications with their bugs. fixed/wrongfix: only the classes a fix replaces,
// put in front of targets on the class path, so every version has the same class names.
val targets: SourceSet = sourceSets.create("targets")
val variants = listOf("fixed", "wrongfix").map { name -> sourceSets.create(name) }

dependencies {
    "api"(project(":trace-model"))
    "targetsImplementation"("com.h2database:h2:2.3.232")
    "targetsCompileOnly"(libs.jspecify)
    variants.forEach {
        "${it.name}CompileOnly"(libs.jspecify)
        "${it.name}Implementation"(targets.output)
    }
    "testImplementation"(targets.output)
}

// The harness finds the class paths of all versions through this resource.
val classPaths = tasks.register("classPaths") {
    val directory = layout.buildDirectory.dir("generated/classpaths")
    val buggy = targets.runtimeClasspath
    val overlays = variants.associate { it.name to it.java.destinationDirectory }
    dependsOn(buggy, variants.map { it.classesTaskName })
    outputs.dir(directory)
    inputs.files(buggy, overlays.values)
    doLast {
        val base = buggy.files.filter { it.exists() }.joinToString(File.pathSeparator)
        val lines = mutableListOf("buggy=$base")
        overlays.forEach { (name, classes) ->
            lines += "$name=${classes.get().asFile}${File.pathSeparator}$base"
        }
        // The paths never change, but users' tests must run again when any target class does.
        val digest = MessageDigest.getInstance("SHA-256")
        (buggy.files + overlays.values.map { it.get().asFile })
            .flatMap { it.walk().filter(File::isFile).sorted().toList() }
            .forEach { digest.update(it.readBytes()) }
        lines += "fingerprint=" + HexFormat.of().formatHex(digest.digest())
        directory.get().file("scenario-classpaths.properties").asFile
            .writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

sourceSets.main { resources.srcDir(classPaths) }

tasks.test {
    // Every test waits for its own JVMs, so running them side by side is safe.
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", "6")
}
