description = "Local session browser and JSON interface"
dependencies {
    "api"(project(":experiment"))
    "implementation"(project(":trace-store"))
    "implementation"("com.fasterxml.jackson.core:jackson-core:2.18.2")
}
