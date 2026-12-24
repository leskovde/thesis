description = "Isolated replay of recorded calls"
dependencies {
    "api"(project(":trace-model"))
    "implementation"(project(":trace-store"))
    "implementation"(project(":boundary"))
    "implementation"(libs.byte.buddy)
}

val opens = listOf("java.lang", "java.io", "java.util", "java.util.concurrent", "java.util.concurrent.atomic", "java.util.function", "java.math", "java.time", "java.time.zone", "jdk.internal.misc",
    // The tests describe lambdas as the recorder does.
    "jdk.internal.access", "jdk.internal.reflect",
    // Writers keep encoders and their buffers.
    "java.nio", "java.nio.charset", "sun.nio.cs", "java.util.concurrent.locks", "sun.util.locale")
    .map { "--add-opens=java.base/$it=ALL-UNNAMED" } + "--add-opens=java.sql/java.sql=ALL-UNNAMED"

tasks.withType<Test>().configureEach { jvmArgs(opens) }

tasks.register<JavaExec>("benchmark") {
    dependsOn("testClasses")
    classpath = project.the<JavaPluginExtension>().sourceSets["test"].runtimeClasspath
    mainClass = "cz.cuni.mff.d3s.autodebugger.replay.Throughput"
    jvmArgs(opens)
}
