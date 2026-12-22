plugins { application }
application {
    applicationName = "autodebugger"
    mainClass = "cz.cuni.mff.d3s.autodebugger.cli.Main"
}
dependencies {
    implementation(project(":server"))
    implementation(project(":condition"))
    implementation(project(":fixcheck"))
    implementation(project(":gate"))
    implementation(libs.picocli)
    testImplementation(project(":trace-store"))
    testImplementation(testFixtures(project(":contrast")))
}
tasks.test {
    dependsOn(tasks.installDist)
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED")
}
tasks.register<JavaExec>("checkoutTrace") {
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "cz.cuni.mff.d3s.autodebugger.cli.CheckoutTrace"
    args(layout.buildDirectory.dir("demo").get().asFile, providers.gradleProperty("count").getOrElse("501"))
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED")
}

tasks.compileJava { options.compilerArgs.add("-parameters") }
