plugins {
  kotlin("jvm") version "2.4.21"
}

group = "org.example"
version = "1.0-SNAPSHOT"

repositories {
  mavenCentral()
}

val ktorVersion = "3.3.1"

dependencies {
  implementation("io.ktor:ktor-server-core:$ktorVersion")
  implementation("io.ktor:ktor-server-netty:$ktorVersion")
  implementation("io.ktor:ktor-server-html-builder:$ktorVersion")
  implementation("org.slf4j:slf4j-simple:2.0.17")
  testImplementation(kotlin("test"))
}

kotlin {
  jvmToolchain(26)
}

tasks.test {
  useJUnitPlatform()
}

// Run the solver visualizer web server: ./gradlew visualize  (http://localhost:8080)
tasks.register<JavaExec>("visualize") {
  group = "application"
  description = "Starts the solver visualizer web server."
  classpath = sourceSets["main"].runtimeClasspath
  mainClass.set("org.example.visualizer.VisualizerServerKt")
  standardInput = System.`in`
}
