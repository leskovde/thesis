description = "Local session browser and JSON interface"
dependencies {
    "api"(project(":experiment"))
    "runtimeOnly"(project(":ui"))
    "implementation"(project(":trace-store"))
    "implementation"("com.fasterxml.jackson.core:jackson-core:2.18.2")
}
