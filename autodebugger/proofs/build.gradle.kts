import java.io.ByteArrayOutputStream

description = "Bend model, laws and proofs, and the comparison of the model with the Java code"

dependencies {
    "testImplementation"(project(":trace-model"))
    "testImplementation"(project(":evidence"))
    "testImplementation"(project(":contrast"))
}

val bend = providers.environmentVariable("BEND").orNull?.let(::File)
    ?: File(System.getProperty("user.home"), ".bend/bin/bend")
val bendInstalled = bend.canExecute()
val sources = layout.projectDirectory.dir("bend")
val rejected = layout.projectDirectory.dir("rejected")
val models = layout.buildDirectory.dir("model")

if (!bendInstalled) {
    logger.warn("proofs: Bend is not installed at $bend, so proofs and conformance are SKIPPED")
}

abstract class Bend : DefaultTask() {
    @get:Inject abstract val processes: ExecOperations

    fun run(program: File, vararg arguments: String): Pair<Int, String> {
        val output = ByteArrayOutputStream()
        val result = processes.exec {
            commandLine(listOf(program.path) + arguments)
            environment("BEND_NO_TELEMETRY", "1")
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        return result.exitValue to output.toString()
    }
}

val checkProofs by tasks.registering(Bend::class) {
    group = "verification"
    description = "Checks every Bend proof, and that Bend rejects false and unfinished ones"
    onlyIf("Bend is installed") { bendInstalled }
    inputs.dir(sources)
    inputs.dir(rejected)
    inputs.file(bend).optional()
    val report = layout.buildDirectory.file("proofs/verdict.txt")
    outputs.file(report)
    doLast {
        val files = sources.asFile.listFiles().orEmpty().filter { it.extension == "bend" }.sorted()
        // Bend refuses these too; reading the text guards against a change of that rule.
        val escape = Regex("""@unsafe|\?\w|^\s*import\s+(?!Base\s*$|\./\w+\.bend as \w+\s*$)""", RegexOption.MULTILINE)
        for (file in files) {
            val code = file.readLines().joinToString("\n") { it.substringBefore("#") }
            escape.find(code)?.let { throw GradleException("$file uses an escape: '${it.value.trim()}'") }
        }
        val verdicts = files.map { file ->
            val (exit, output) = run(bend, file.path, "--check-only")
            val laws = file.name == "LAWS.bend" // states the laws; PROOF.bend proves them
            if (!laws && (exit != 0 || !output.contains("ALL PROOFS CHECK"))) {
                throw GradleException("${file.name}: $output")
            }
            "${file.name}: ${if (laws) "claims only" else "ALL PROOFS CHECK"}"
        }
        for (file in rejected.asFile.listFiles().orEmpty().sorted()) {
            val (exit, output) = run(bend, file.path, "--check-only")
            if (exit == 0 || !output.contains("SOME PROOFS FAIL")) {
                throw GradleException("Bend accepted ${file.name}, which must be rejected: $output")
            }
        }
        report.get().asFile.writeText(verdicts.joinToString("\n", postfix = "\n"))
    }
}

val compileModel by tasks.registering(Bend::class) {
    description = "Compiles the proven model to JavaScript"
    onlyIf("Bend is installed") { bendInstalled }
    inputs.dir(sources)
    inputs.file(bend).optional()
    outputs.dir(models)
    doLast {
        for (name in listOf("snapshot", "evidence")) {
            val module = models.get().file("$name.mjs").asFile
            val (exit, output) = run(bend, sources.file("$name.bend").asFile.path, "-o", module.path)
            if (exit != 0) throw GradleException(output)
        }
    }
}

tasks.test {
    if (bendInstalled) {
        dependsOn(compileModel)
        inputs.dir(models)
        systemProperty("models", models.get().asFile.path)
    }
    inputs.dir("src/test/js")
    systemProperty("runners", file("src/test/js").path)
}

tasks.check { dependsOn(checkProofs) }
