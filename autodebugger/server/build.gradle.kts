description = "Local session browser and JSON interface"
dependencies {
    "api"(project(":experiment"))
    "implementation"(project(":agent"))
    "implementation"(libs.byte.buddy)
    "runtimeOnly"(project(":ui"))
    "implementation"(project(":trace-store"))
    "implementation"("com.fasterxml.jackson.core:jackson-core:2.18.2")
}
