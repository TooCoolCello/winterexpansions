plugins {
    `java-library`
}

// Zero Minecraft or loader dependencies: that is the point of this project.
group = property("mod_group").toString()
version = property("mod_version").toString()

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:${property("junit_version")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21 // runs on both the Java 21 (1.21.1) and Java 25 (26.x) targets
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
    systemProperty("winterexpansions.root", rootDir.absolutePath) // ConfigReferenceCheck writes CONFIG_REFERENCE.md there
    inputs.file(rootProject.file("CONFIG_REFERENCE.md")).optional()
}
