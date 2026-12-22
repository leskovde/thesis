description = "The recorder: attaches to a JVM, instruments methods and writes call records."

val isolated by configurations.creating

dependencies {
    "api"(project(":trace-model"))
    "implementation"(project(":trace-store"))
    "implementation"(project(":boundary"))
    // Only the ASM copy inside Byte Buddy is used, see docs in agent/README.md.
    "implementation"(libs.byte.buddy)
    isolated(project(":trace-model"))
    isolated(project(":trace-store"))
    isolated(project(":boundary"))
    "testImplementation"(project(":replayer"))
    "testImplementation"(project(":scenarios"))
    "testRuntimeOnly"("com.h2database:h2:2.2.224")
}

// One jar for the target JVM. Its root holds only the tiny bridge that instrumented code calls;
// everything else sits under isolated/, where no application class loader can see it.
val agentJar by tasks.registering(Jar::class) {
    archiveFileName = "auto-debugger-agent.jar"
    destinationDirectory = layout.buildDirectory.dir("agent")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    val boot = "cz/cuni/mff/d3s/autodebugger/agent/boot/**"
    from(sourceSets.main.map { it.output.classesDirs }) { include(boot) }
    into("isolated") {
        from(sourceSets.main.map { it.output.classesDirs }) { exclude(boot) }
        from(isolated.elements.map { jars -> jars.map { zipTree(it) } }) {
            exclude("META-INF/**")
        }
        from(configurations.runtimeClasspath.map { path ->
            path.filter { it.name.startsWith("byte-buddy") }.map { zipTree(it) }
        }) {
            include("net/bytebuddy/jar/asm/*.class")
        }
        includeEmptyDirs = false
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
    manifest {
        val launcher = "cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher"
        attributes(
            "Main-Class" to launcher,
            "Premain-Class" to launcher,
            "Agent-Class" to launcher,
            "Can-Retransform-Classes" to "true",
        )
    }
}

// The client finds the agent as a resource, so depending on this module is enough to attach.
tasks.processResources { from(agentJar) }

// Each test spends its time in target JVMs of its own, so a few can run side by side.
tasks.test {
    // In a target, the agent opens these by itself. Here the copying code is also tested directly.
    jvmArgs(
        "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        // To rebuild a lambda that the JDK made.
        "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
    )
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", "3")
}

tasks.register<JavaExec>("benchmark") {
    description = "Measures attach time and the cost of recorded calls."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "cz.cuni.mff.d3s.autodebugger.agent.Benchmark"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}
