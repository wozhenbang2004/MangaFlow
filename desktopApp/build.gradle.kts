import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask
import java.io.RandomAccessFile
import java.util.Base64

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("net.java.dev.jna:jna-platform:5.18.1")
}

val mangaVersion = providers.gradleProperty("mangaVersionName").orElse("0.1.0")

compose.desktop {
    application {
        mainClass = "dev.mangaflow.desktop.MainKt"
        // Skiko FrameWatcher requests collection for native graphics resources.
        // Let G1 honor the request concurrently instead of forcing a full pause.
        if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            jvmArgs += "-XX:+ExplicitGCInvokesConcurrent"
        }
        jvmArgs += listOf(
            "-Dmangaflow.version=${mangaVersion.get()}",
            "-Dcompose.interop.blending=true",
            "-Djava.net.useSystemProxies=true",
            // JavaFX's HTTP/2 loader captures the first CookieHandler for the life of its client.
            "-Dcom.sun.webkit.useHTTP2Loader=false",
        )
        buildTypes.release.proguard {
            // Keep the verified Kotlin/Compose bytecode intact: ProGuard 7.8.0 emitted
            // invalid ReaderScreenKt stack maps with Kotlin 2.4.21 (JVM VerifyError).
            // This disables desktop bytecode processing, not JVM verification.
            isEnabled.set(false)
            optimize.set(false)
            obfuscate.set(false)
            joinOutputJars.set(false)
            configurationFiles.from(project.file("compose-desktop.pro"))
        }
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            // Installed launcher and configuration names are also used by the updater and Relay.
            packageName = "MangaFlow"
            packageVersion = mangaVersion.get().substringBefore('-')
            description = "Kayo"
            vendor = "Kayo"
            modules("java.desktop", "java.net.http", "java.naming", "java.management", "jdk.management", "jdk.jfr", "jdk.management.jfr", "java.scripting", "jdk.unsupported", "jdk.crypto.ec", "jdk.accessibility", "jdk.jsobject", "jdk.xml.dom", "java.xml", "java.logging", "java.datatransfer", "jdk.unsupported.desktop", "java.prefs", "java.sql", "jdk.zipfs")
            windows {
                menuGroup = "Kayo"
                shortcut = true
                dirChooser = true
                upgradeUuid = "6e16a804-1c0c-4a84-a348-631288194ff9"
                iconFile.set(project.file("icons/mangaflow.ico"))
            }
        }
    }
}

// JDK 21 derives MSI product and shortcut captions from the stable launcher filename.
val windowsInstallerResources = layout.projectDirectory.dir("packaging/windows")
tasks.withType<AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.Msi || targetFormat == TargetFormat.Exe) {
        inputs.dir(windowsInstallerResources)
        freeArgs.addAll("--resource-dir", "\"${windowsInstallerResources.asFile.invariantSeparatorsPath}\"")
    }
}

if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
    val onArm = System.getProperty("os.arch").equals("aarch64", ignoreCase = true)
    val backdropArchitecture = if (onArm) "ARM64" else "x64"
    val backdropResources = if (onArm) "win32-aarch64" else "win32-x86-64"
    val backdropSource = rootProject.layout.projectDirectory.dir("native/windows-glass")
    val backdropBuild = layout.buildDirectory.dir("native/windows-glass")
    val backdropBinary = backdropBuild.map { it.file("Release/kayo_glass.dll") }
    val buildWindowsBackdrop by tasks.registering(Exec::class) {
        inputs.dir(backdropSource)
        inputs.property("architecture", backdropArchitecture)
        outputs.file(backdropBinary)
        commandLine("powershell.exe", "-NoProfile", "-File", backdropSource.file("build.ps1").asFile.path,
            "-BuildDirectory", backdropBuild.get().asFile.path, "-Architecture", backdropArchitecture)
    }
    tasks.processResources {
        dependsOn(buildWindowsBackdrop)
        from(rootProject.file("app/src/main/res/drawable-nodpi/kayo_opening.webp"))
        from(backdropBinary) { into(backdropResources) }
    }
    val systemRoot = providers.environmentVariable("SystemRoot")
    val redistDirectory = providers.gradleProperty("mangaWindowsVcRuntimeDir")
        .orElse(systemRoot.map { "$it/System32" })
    val runtimeNames = listOf("msvcp140.dll", "vcruntime140.dll", "vcruntime140_1.dll")
    tasks.withType<AbstractJLinkTask>().configureEach {
        inputs.files(redistDirectory.map { root -> runtimeNames.map { file("$root/$it") } })
        doLast {
            val redist = file(redistDirectory.get())
            val bin = destinationDir.get().asFile.resolve("bin")
            val script = """
                ${'$'}ErrorActionPreference = 'Stop'
                ${'$'}files = @('msvcp140.dll','vcruntime140.dll','vcruntime140_1.dll')
                ${'$'}versions = foreach (${'$'}name in ${'$'}files) {
                    ${'$'}path = Join-Path ${'$'}env:KAYO_BUILD_VC_REDIST ${'$'}name
                    ${'$'}info = (Get-Item -LiteralPath ${'$'}path).VersionInfo
                    if ((Get-AuthenticodeSignature -LiteralPath ${'$'}path).Status -ne 'Valid') {
                        throw "Unverified Visual C++ runtime: ${'$'}name"
                    }
                    [version]::new(${'$'}info.FileMajorPart, ${'$'}info.FileMinorPart, ${'$'}info.FileBuildPart, ${'$'}info.FilePrivatePart)
                }
                if (@(${'$'}versions | Select-Object -Unique).Count -ne 1 -or ${'$'}versions[0] -lt [version]'14.40.0.0') {
                    throw 'The Windows player requires a consistent Visual C++ runtime, version 14.40 or newer.'
                }
            """.trimIndent()
            val powershell = file("${systemRoot.get()}/System32/WindowsPowerShell/v1.0/powershell.exe")
            val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
            val validation = ProcessBuilder(powershell.path, "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).apply {
                environment()["KAYO_BUILD_VC_REDIST"] = redist.absolutePath
                environment()["PSModulePath"] = powershell.parentFile.resolve("Modules").path
                redirectErrorStream(true)
            }.start()
            val result = validation.inputStream.bufferedReader().use { it.readText().trim() }
            check(validation.waitFor() == 0) { "Could not validate the Windows redistributable at $redist. $result" }
            // jlink can copy an older app-local CRT from the JDK. That copy takes
            // precedence over the installed CRT when MediaMP loads its native filters.
            runtimeNames.forEach { name -> redist.resolve(name).copyTo(bin.resolve(name), overwrite = true) }
        }
    }
}

tasks.withType<Jar>().configureEach { manifest.attributes["Implementation-Version"] = mangaVersion.get() }
tasks.withType<Test>().configureEach { enabled = false }

tasks.withType<AbstractProguardTask>().configureEach {
    // ProGuard writes wall-clock DOS timestamps into every output JAR. Normalize
    // its output before both jpackage routes copy it into installers and app images.
    doLast {
        destinationDir.get().asFile.listFiles { file -> file.extension == "jar" }.orEmpty().forEach { jar ->
            RandomAccessFile(jar, "rw").use { zip ->
                var end = zip.length() - 22
                val first = (end - 65_535).coerceAtLeast(0)
                while (end >= first) {
                    zip.seek(end)
                    if (zip.readInt() == 0x504b0506) {
                        zip.seek(end + 20)
                        if (zip.readZipShort() == zip.length() - end - 22) break
                    }
                    end--
                }
                check(end >= first) { "Missing ZIP end record in ${jar.name}" }
                zip.seek(end + 8)
                val diskEntries = zip.readZipShort()
                val entries = zip.readZipShort()
                val directorySize = zip.readZipInt()
                var central = zip.readZipInt()
                check(entries == diskEntries && entries < 65_535 && central + directorySize == end) {
                    "Unsupported ProGuard ZIP layout in ${jar.name}"
                }
                repeat(entries.toInt()) {
                    zip.seek(central)
                    check(zip.readInt() == 0x504b0102) { "Invalid ZIP directory in ${jar.name}" }
                    zip.seek(central + 28)
                    val variableBytes = zip.readZipShort() + zip.readZipShort() + zip.readZipShort()
                    zip.seek(central + 42)
                    val local = zip.readZipInt()
                    check(local + 30 <= central) { "Invalid ZIP entry offset in ${jar.name}" }
                    zip.seek(local)
                    check(zip.readInt() == 0x504b0304) { "Invalid ZIP entry in ${jar.name}" }
                    // 1980-01-01 00:00 in little endian. Leave compressed bytes and alignment intact.
                    zip.seek(local + 10)
                    zip.writeInt(0x00002100)
                    zip.seek(central + 12)
                    zip.writeInt(0x00002100)
                    central += 46 + variableBytes
                }
                check(central == end) { "Unexpected ZIP directory data in ${jar.name}" }
            }
        }
    }
}

private fun RandomAccessFile.readZipShort(): Long {
    val low = readUnsignedByte()
    return (low or (readUnsignedByte() shl 8)).toLong()
}

private fun RandomAccessFile.readZipInt(): Long = Integer.reverseBytes(readInt()).toLong() and 0xffffffffL
