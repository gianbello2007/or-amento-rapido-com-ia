plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    api("com.anthropic:anthropic-java:3.21.0")
    testImplementation("junit:junit:4.13.2")
}

// Os testes usam os mesmos CSV do projeto (pasta dados/ na raiz do repositório).
tasks.test {
    systemProperty("dados.dir", rootProject.file("../dados").absolutePath)
}
