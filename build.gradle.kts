import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.zip.ZipFile

plugins {
    kotlin("jvm") version "2.3.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.0"
    id("org.jetbrains.compose") version "1.10.0"
}

group = "com.keepconnect.pro"
version = "1.1.4"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("org.json:json:20240303")
    implementation("com.github.mwiede:jsch:2.28.8")

    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.zxing:javase:3.5.3")

    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    testImplementation(kotlin("test"))
}

tasks.processResources {
    val privateProps = project.file("local_private.properties")
    if (privateProps.exists()) {
        from(privateProps) {
            rename { "kpc_private_config.properties" }
        }
    }
}

tasks.test {
    useJUnitPlatform()
}

compose.desktop {
    application {
        mainClass = "com.keepconnect.pro.MainKt"
        val jpackageJdk = file("${System.getProperty("user.home")}/.jdks/openjdk-27.0.1.1")
        if (file("$jpackageJdk/bin/jpackage.exe").exists()) {
            javaHome = jpackageJdk.absolutePath
        }

        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8",
            "-Dsun.java2d.uiScale.enabled=true"
        )

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "KeepConnectPro"
            packageVersion = "1.1.4"
            description = "KeepConnect Pro — Multi-Core Anti-Censorship VPN, Proxy & Network Diagnostics Suite for Windows"
            vendor = "KeepConnect Pro"
            copyright = "GPL-3.0 License"
            modules(
                "java.instrument",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.prefs",
                "java.security.jgss",
                "jdk.crypto.ec",
                "jdk.unsupported"
            )
            windows {
                menuGroup = "KeepConnect Pro"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "8f6d2c19-4a51-4e7b-9d8c-2b5a7c9e1120"
                iconFile.set(project.file("src/main/resources/app_icon.ico"))
            }
        }
    }
}

// Compose Desktop 1.10 / Skiko 0.9.37 omits icudtl.dat from app/ when setting -Dskiko.library.path=$APPDIR,
// causing Skia ParagraphBuilder to abort with EXCEPTION_ILLEGAL_INSTRUCTION on Windows.
// Ensure icudtl.dat is always extracted right next to skiko-windows-x64.dll in every app image & installer!
tasks.matching { it.name in setOf("createDistributable", "createReleaseDistributable", "packageExe", "packageMsi") }.configureEach {
    doLast {
        val skikoJar = configurations.runtimeClasspath.get().files.firstOrNull {
            it.name.startsWith("skiko-awt-runtime-windows-x64") && it.name.endsWith(".jar")
        }
        val appDirs = listOf(
            layout.buildDirectory.dir("compose/binaries/main/app/KeepConnectPro/app").get().asFile,
            layout.buildDirectory.dir("compose/binaries/main-release/app/KeepConnectPro/app").get().asFile
        ).filter { it.isDirectory }

        if (skikoJar != null && skikoJar.isFile && appDirs.isNotEmpty()) {
            ZipFile(skikoJar).use { zf ->
                val entry = zf.getEntry("icudtl.dat")
                if (entry != null) {
                    val bytes = zf.getInputStream(entry).readBytes()
                    appDirs.forEach { appDir ->
                        val target = File(appDir, "icudtl.dat")
                        target.writeBytes(bytes)
                        logger.lifecycle("Bundled Skiko ICU data (${bytes.size} bytes) -> ${target.absolutePath}")
                    }
                }
            }
        }
    }
}
