description = "The evidence format and the independent checker"

// Nothing else: the checker must not depend on the code whose claims it checks.
dependencies {
    "api"(project(":trace-model"))
    "implementation"(project(":trace-store"))
}
