import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

// Windows-App von PicTresor (Compose for Desktop). Teilt Tresor-Format, Verschlüsselung und Abgleich mit der
// Android-App über :core. Bauen: ./gradlew -Ppictresor.android=false :desktop:packageMsi (unter Windows).
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

fun prop(name: String): String? = (project.findProperty(name) as String?) ?: System.getenv(name)

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("net.java.dev.jna:jna-platform:5.15.0")
    implementation("org.apache.pdfbox:pdfbox:3.0.3")
}

val versionCode = prop("VERSION_CODE")?.toIntOrNull() ?: 1

// Build-Konfiguration (Client-IDs sind nicht geheim) als Ressource in die App legen
val generateConfig by tasks.registering {
    val out = layout.buildDirectory.dir("generated/config")
    val values = mapOf(
        "version" to "1.0.$versionCode",
        "msClientId" to (prop("MS_CLIENT_ID")?.takeIf { it.isNotBlank() } ?: "9ec5ea3c-570d-4f4b-81ab-c58cc8db1d56"),
        "googleClientId" to (prop("GOOGLE_DESKTOP_CLIENT_ID") ?: ""),
        "googleClientSecret" to (prop("GOOGLE_DESKTOP_CLIENT_SECRET") ?: ""),
    )
    inputs.property("values", values)
    outputs.dir(out)
    doLast {
        val f = out.get().file("pictresor.properties").asFile
        f.parentFile.mkdirs()
        Properties().apply { values.forEach { (k, v) -> setProperty(k, v) } }.store(f.outputStream(), null)
    }
}
sourceSets["main"].resources.srcDir(generateConfig)

compose.desktop {
    application {
        mainClass = "de.olidoh.pictresor.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "PicTresor"
            packageVersion = "1.0.$versionCode"
            description = "Verschlüsselter Dokumenten-Tresor"
            vendor = "olidoh"
            modules("jdk.httpserver", "java.naming", "jdk.crypto.ec")
            windows {
                menuGroup = "PicTresor"
                perUserInstall = true
                shortcut = true
                menu = true
                // Fest, damit neue Versionen die alte ersetzen
                upgradeUuid = "6f1c3d2e-8a4b-4c5d-9e7f-1a2b3c4d5e6f"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
