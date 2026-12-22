description = "Run recorded contrast experiments in an isolated replay worker"
dependencies {
    "api"(project(":contrast"))
    "api"(project(":replayer"))
    "api"(project(":evidence"))
    "implementation"(project(":trace-store"))
    "testImplementation"(testFixtures(project(":contrast")))
}

tasks.withType<Test>().configureEach {
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED")
}

tasks.register<JavaExec>("checkoutEvidence") {
    dependsOn("testClasses")
    classpath = project.the<JavaPluginExtension>().sourceSets["test"].runtimeClasspath
    mainClass = "cz.cuni.mff.d3s.autodebugger.experiment.EvidenceTest"
    args(layout.buildDirectory.dir("evidence").get().asFile)
}
