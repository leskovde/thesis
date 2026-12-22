description = "Run recorded contrast experiments in an isolated replay worker"
dependencies {
    "api"(project(":contrast"))
    "api"(project(":replayer"))
    "testImplementation"(testFixtures(project(":contrast")))
}

tasks.withType<Test>().configureEach {
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED")
}
