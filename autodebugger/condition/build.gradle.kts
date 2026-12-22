description = "Try to refute a condition that is said to tell when calls go wrong"
dependencies {
    "api"(project(":experiment"))
    "implementation"(project(":trace-store"))
    "implementation"(libs.byte.buddy)
}

val opens = listOf("java.lang", "java.util").map { "--add-opens=java.base/$it=ALL-UNNAMED" }

tasks.withType<Test>().configureEach { jvmArgs(opens) }
