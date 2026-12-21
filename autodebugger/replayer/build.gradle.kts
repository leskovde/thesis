description = "Isolated replay of recorded calls"
dependencies {
    "api"(project(":trace-model"))
    "implementation"(project(":trace-store"))
    "implementation"(libs.byte.buddy)
}

tasks.withType<Test>().configureEach {
    jvmArgs(listOf("java.lang", "java.io", "java.util", "java.math", "java.time", "jdk.internal.misc")
        .map { "--add-opens=java.base/$it=ALL-UNNAMED" })
}
