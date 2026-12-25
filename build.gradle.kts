plugins {
    java
}

group = "dev.basavarajpatil660"
version = "1.2.0"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21-R0.1-SNAPSHOT")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

val runClassifierTest = tasks.register<JavaExec>("runClassifierTest") {
    group = "verification"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.basavarajpatil660.updateready.ClassifierTest")
    jvmArgs("-ea")
}

tasks.check {
    dependsOn(runClassifierTest)
}
