rootProject.name = "autodebugger"

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { mavenCentral() }
}

// Every folder with a build file is a module, so parallel work never conflicts on this file.
rootDir.listFiles().orEmpty()
    .filter { it.resolve("build.gradle.kts").isFile && it.name != "build-logic" }
    .sortedBy { it.name }
    .forEach { include(it.name) }
