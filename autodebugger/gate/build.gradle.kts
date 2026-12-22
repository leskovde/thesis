description = "Decide whether a change obeys its contracts on checked calls"
evaluationDependsOn(":scenarios")
val targets = project(":scenarios").extensions.getByType<SourceSetContainer>()["targets"]

dependencies {
    "api"(project(":fixcheck"))
    "implementation"(libs.byte.buddy)
    "testImplementation"(project(":trace-store"))
    "testImplementation"(project(":scenarios"))
    "testImplementation"(project(":agent"))
    "testImplementation"(targets.output)
}

tasks.test {
    systemProperty("targets", targets.java.destinationDirectory.get().asFile)
    systemProperty("checks", sourceSets.test.get().java.destinationDirectory.get().asFile)
    jvmArgs("--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.lang=ALL-UNNAMED")
}
