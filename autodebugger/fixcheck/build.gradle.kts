description = "Compare two program versions on the same recorded calls"

evaluationDependsOn(":scenarios")
val targets = project(":scenarios").extensions.getByType<SourceSetContainer>()["targets"]
val overlays = listOf("refactor", "wrong").map { sourceSets.create(it) }

dependencies {
    "api"(project(":experiment"))
    "implementation"(project(":trace-store"))
    "testImplementation"(project(":agent"))
    "testImplementation"(project(":scenarios"))
    "testImplementation"(targets.output)
    overlays.forEach { "${it.name}Implementation"(targets.output) }
}

tasks.test {
    jvmArgs(
        listOf("java.lang", "java.util", "java.util.concurrent").map { "--add-opens=java.base/$it=ALL-UNNAMED" })
    systemProperty("fixcheckStudy", providers.gradleProperty("fixcheckStudy").orElse("false").get())
    testLogging { showStandardStreams = true }
    overlays.forEach {
        dependsOn(it.classesTaskName)
        inputs.files(it.output)
        systemProperty(it.name, it.java.destinationDirectory.get().asFile)
    }
}
