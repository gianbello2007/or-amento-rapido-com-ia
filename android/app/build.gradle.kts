import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Versão do app: aumente aqui a cada atualização (o versionCode precisa sempre subir).
val versao = Properties().apply { rootProject.file("versao.properties").inputStream().use { load(it) } }

// Assinatura: a mesma chave sempre, para o celular aceitar as atualizações sem
// apagar os dados. Vem de keystore.properties (local) ou de variáveis de ambiente (GitHub Actions).
val assinatura = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun segredo(nome: String, env: String): String? = assinatura.getProperty(nome) ?: System.getenv(env)

android {
    namespace = "br.com.orcamentorapido.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "br.com.orcamentorapido.app"
        minSdk = 26
        targetSdk = 37
        versionCode = versao.getProperty("versionCode").toInt()
        versionName = versao.getProperty("versionName")
    }

    signingConfigs {
        val arquivo = segredo("storeFile", "ANDROID_KEYSTORE_FILE")
        if (arquivo != null) {
            create("loja") {
                storeFile = rootProject.file(arquivo)
                storePassword = segredo("storePassword", "ANDROID_KEYSTORE_PASSWORD")
                keyAlias = segredo("keyAlias", "ANDROID_KEY_ALIAS")
                keyPassword = segredo("keyPassword", "ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Sem encolher o código: o SDK da Anthropic usa reflexão (Jackson).
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("loja") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module",
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// Os dados iniciais do app são os mesmos CSV da pasta dados/ do repositório.
abstract class CopiarDados : DefaultTask() {
    @get:InputFiles abstract val arquivos: ConfigurableFileCollection
    @get:OutputDirectory abstract val destino: DirectoryProperty

    @TaskAction
    fun copiar() {
        val pasta = destino.get().asFile.resolve("dados")
        pasta.deleteRecursively()
        pasta.mkdirs()
        arquivos.files.forEach { it.copyTo(pasta.resolve(it.name), overwrite = true) }
    }
}

val copiarDados = tasks.register<CopiarDados>("copiarDados") {
    arquivos.from(rootProject.fileTree("../dados") { include("*.csv") })
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copiarDados, CopiarDados::destino)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Testes das telas no computador (Robolectric), com prints das telas.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
