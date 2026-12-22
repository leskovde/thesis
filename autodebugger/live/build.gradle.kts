description = "End-to-end: attach to the running scenarios, record, detach, replay."

evaluationDependsOn(":scenarios")
val targets = project(":scenarios").extensions.getByType<SourceSetContainer>()["targets"]

dependencies {
    "testImplementation"(project(":experiment"))
    "testImplementation"(project(":condition"))
    "testImplementation"(targets.output)
    "testImplementation"(project(":agent"))
    "testImplementation"(project(":replayer"))
    "testImplementation"(project(":scenarios"))
    "testImplementation"(project(":server"))
    "testImplementation"(project(":trace-store"))
}

tasks.test {
    systemProperty("conditionSeeds", providers.gradleProperty("conditionSeeds").orElse("").get())
    inputs.dir("conditions")
    systemProperty("billingStudy", providers.gradleProperty("billingStudy").orElse("false").get())
    testLogging { showStandardStreams = true }
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", "2")
}
