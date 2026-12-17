import com.android.aapt.Resources
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.api.tasks.testing.Test
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties
import java.util.zip.CRC32
import java.util.zip.ZipFile

plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jlleitschuh.gradle.ktlint") version "12.1.0"
    id("checkstyle")
    id("com.diffplug.spotless") version "6.25.0"
}

apply(from = rootProject.file("../../config/config-codestyle.gradle"))
apply(from = "scripts/readable-licenses.gradle.kts")

dependencyLocking {
    lockAllConfigurations()
}

configurations.configureEach {
    resolutionStrategy.eachDependency {
        val version = requested.version ?: return@eachDependency
        require(
            '+' !in version && '[' !in version && ']' !in version &&
                '(' !in version && ')' !in version &&
                !version.startsWith("latest.") && !version.endsWith("-SNAPSHOT"),
        ) {
            "Dynamic dependency versions are forbidden: " +
                "${requested.group}:${requested.name}:$version"
        }
    }
}

val appVersionCode = 1_000_022
require(appVersionCode in 1..2_100_000_000) {
    "Android versionCode must satisfy the product contract 1..2100000000"
}
val disabledChannelUrl = "TODO_SET_CHANNEL_URL"
val courierLicenseAssets by tasks.registering(Sync::class) {
    from("src/main/license-assets") {
        include("licenses/LICENSE", "licenses/LICENSE.ru.md", "licenses/android-jvm-NOTICES.txt")
    }
    into(layout.buildDirectory.dir("generated/courier-license-assets"))
}
val localProperties = Properties()
val localPropertiesFile = file("local.properties")
if (localPropertiesFile.isFile) {
    localPropertiesFile.inputStream().use(localProperties::load)
}
val configuredChannelUrl =
    System.getenv("VOBOOST_CHANNEL_URL")
        ?.takeIf(String::isNotBlank)
        ?: localProperties.getProperty("ota.channelUrl")
        ?: disabledChannelUrl
val debuggableBuild = providers.gradleProperty("debuggable").orNull == "true"
val unsignedRelease = providers.gradleProperty("voboostUnsignedRelease").orNull == "true"
val protectedPackaging =
    System.getenv("VOBOOST_PROTECTED_RELEASE") == "1" ||
        System.getenv("VOBOOST_CI_RELEASE") == "1"
val embeddedProductPublicKeyPem =
    System.getenv("VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM")
        ?.takeIf(String::isNotBlank)
        ?.let(::file)
require(!unsignedRelease || !debuggableBuild) {
    "Unsigned preparation requires a non-debuggable build"
}
require(
    !unsignedRelease ||
        listOf(
            System.getenv("KEYSTORE_PASSWORD"),
            System.getenv("VOBOOST_RELEASE_KEYSTORE_FILE"),
            providers.gradleProperty("voboostKeystorePassword").orNull,
            providers.gradleProperty("voboostReleaseKeystoreFile").orNull,
        ).all { it.isNullOrEmpty() },
) { "Unsigned preparation must not receive signing credentials" }
require(!unsignedRelease || embeddedProductPublicKeyPem?.isFile == true) {
    "Unsigned preparation requires VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM"
}

fun ed25519RawRoot(pemBytes: ByteArray): ByteArray {
    val text = pemBytes.toString(Charsets.US_ASCII).trim()
    val match =
        requireNotNull(
            Regex(
                "^-----BEGIN PUBLIC KEY-----\\s+([A-Za-z0-9+/" +
                    "=\\r\\n]+)\\s+-----END PUBLIC KEY-----$",
            )
                .matchEntire(text),
        ) { "Product public key must be one PEM PUBLIC KEY block" }
    val der = Base64.getMimeDecoder().decode(match.groupValues[1])
    val prefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)
    require(der.size == prefix.size + 32 && der.copyOfRange(0, prefix.size).contentEquals(prefix)) {
        "Product public key must be an exact Ed25519 SPKI"
    }
    KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(der))
    return der.copyOfRange(prefix.size, der.size)
}

val generatedProductRoot =
    layout.buildDirectory.file("generated/product-root/config/release-public.pem")
val prepareEmbeddedProductRoot =
    embeddedProductPublicKeyPem?.let { source ->
        tasks.register("prepareEmbeddedProductRoot") {
            inputs.file(source)
            outputs.file(generatedProductRoot)
            doLast {
                val bytes = source.readBytes()
                ed25519RawRoot(bytes)
                val target = generatedProductRoot.get().asFile.toPath()
                Files.createDirectories(target.parent)
                val temporary = Files.createTempFile(target.parent, ".release-public.", ".tmp")
                try {
                    Files.write(temporary, bytes)
                    Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } finally {
                    Files.deleteIfExists(temporary)
                }
            }
        }
    }

android {
    namespace = "ru.voboost"
    compileSdk = 34
    buildToolsVersion = "34.0.0"
    ndkVersion = "29.0.14206865"
    testBuildType = "release"

    defaultConfig {
        applicationId = "ru.voboost"
        minSdk = 28
        targetSdk = 28
        versionCode = appVersionCode
        versionName = appVersionCode.toString()
        buildConfigField("String", "LOG_LEVEL", "\"info\"")
        buildConfigField("String", "CHANNEL_URL", "\"$configuredChannelUrl\"")
        buildConfigField("boolean", "OTA_DISABLED", "${configuredChannelUrl == disabledChannelUrl}")
        testInstrumentationRunner = "ru.voboost.ota.EmulatorInteropInstrumentation"
    }

    signingConfigs {
        create("release") {
            val password =
                System.getenv("KEYSTORE_PASSWORD")
                    ?: providers.gradleProperty("voboostKeystorePassword").orNull
                    ?: ""
            storeFile =
                System.getenv("VOBOOST_RELEASE_KEYSTORE_FILE")
                    ?.takeIf(String::isNotBlank)
                    ?.let(::file)
                    ?: providers.gradleProperty("voboostReleaseKeystoreFile").orNull?.let(::file)
                    ?: layout.buildDirectory.file("missing-release-keystore").get().asFile
            storePassword = password
            keyAlias = "voboost"
            keyPassword = password
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = debuggableBuild
            buildConfigField("String", "LOG_LEVEL", if (isDebuggable) "\"debug\"" else "\"info\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (unsignedRelease) null else signingConfigs.getByName("release")
        }
    }

    lint {
        disable.addAll(
            setOf(
                "AndroidGradlePluginVersion",
                "ChromeOsAbiSupport",
                "ExpiredTargetSdkVersion",
                "GradleDependency",
                "ProtectedPermissions",
            ),
        )
        warningsAsErrors = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    buildFeatures.buildConfig = true
    // When a pinned external product root replaces the asset tree, every other
    // file under src/main/assets would silently vanish from the APK. Hold the
    // asset inventory to exactly the release root so any addition fails loudly.
    val pinnedAssetFiles =
        fileTree("src/main/assets") {
            include("**/*")
        }.files.filter(File::isFile)
    val allowedAssetPath = "config/release-public.pem"
    require(
        pinnedAssetFiles.all {
            it.relativeTo(file("src/main/assets")).path == allowedAssetPath
        },
    ) {
        "src/main/assets may only contain $allowedAssetPath; other files " +
            "would disappear from pinned-PEM builds: ${pinnedAssetFiles.map { it.name }}"
    }
    sourceSets.getByName("main").assets.setSrcDirs(
        listOf(
            if (embeddedProductPublicKeyPem != null) {
                generatedProductRoot.get().asFile.parentFile.parentFile
            } else {
                file("src/main/assets")
            },
            courierLicenseAssets,
        ),
    )
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    packaging.resources.excludes += "org/bouncycastle/pqc/**"
    packaging.resources.excludes += "org/bouncycastle/x509/**"
    packaging.resources.excludes += "META-INF/versions/**/OSGI-INF/MANIFEST.MF"
    packaging.resources.excludes += "DebugProbesKt.bin"
    packaging.resources.excludes += "kotlin-tooling-metadata.json"
}

prepareEmbeddedProductRoot?.let { task -> tasks.named("preBuild") { dependsOn(task) } }
tasks.named("preBuild") { dependsOn(courierLicenseAssets) }

androidComponents {
    beforeVariants { variant -> variant.enable = variant.buildType != "debug" }
}

val copyReleaseApk by tasks.registering {
    dependsOn("packageRelease")
    val source =
        layout.buildDirectory.file(
            "outputs/apk/release/" +
                if (unsignedRelease) {
                    "voboost-app-release-unsigned.apk"
                } else {
                    "voboost-app-release.apk"
                },
        )
    val target = layout.buildDirectory.file("outputs/apk/release/voboost-app.apk")
    inputs.file(source)
    outputs.file(target)
    doLast { source.get().asFile.copyTo(target.get().asFile, overwrite = true) }
}

/** Produces non-authoritative product-compositor input from the exact signed APK. */
abstract class ProduceApkEvidenceTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aapt2File: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkSignerFile: RegularFileProperty

    @get:Input
    abstract val sourceCommit: Property<String>

    @get:OutputFile
    abstract val evidenceFile: RegularFileProperty

    @TaskAction
    fun produce() {
        val commit = sourceCommit.get()
        require(commit.matches(Regex("^[0-9a-f]{40}$"))) {
            "voboostSourceCommit must be a full lowercase Git commit"
        }
        val apk = apkFile.get().asFile
        require(apk.isFile && apk.name == "voboost-app.apk") {
            "APK evidence requires the exact final voboost-app.apk"
        }

        val badging = runTool(aapt2File.get().asFile, "dump", "badging", apk.path)
        val packageLine =
            badging.lineSequence().singleOrNull { it.startsWith("package: ") }
                ?: error("aapt2 must report exactly one package line")
        val packageMatch =
            Regex("^package: name='([^']+)' versionCode='([0-9]+)'").find(packageLine)
                ?: error("aapt2 package line is malformed")
        val packageName = packageMatch.groupValues[1]
        val versionCode = packageMatch.groupValues[2].toLongOrNull()
        require(packageName == "ru.voboost") { "APK package must be ru.voboost" }
        require(versionCode != null && versionCode > 0) { "APK versionCode must be positive" }

        val signer =
            runTool(
                apkSignerFile.get().asFile,
                "verify",
                "--verbose",
                "--print-certs",
                apk.path,
            )
        require(
            signer.lineSequence().any {
                it == "Verified using v2 scheme (APK Signature Scheme v2): true" ||
                    it == "Verified using v3 scheme (APK Signature Scheme v3): true" ||
                    it == "Verified using v3.1 scheme (APK Signature Scheme v3.1): true"
            },
        ) { "APK evidence requires a verified v2/v3 signer" }
        require(
            signer.lineSequence().singleOrNull {
                it.startsWith("Number of signers: ")
            } == "Number of signers: 1",
        ) {
            "APK evidence requires exactly one signer"
        }
        val certificateSha256 =
            signer.lineSequence()
                .singleOrNull { it.startsWith("Signer #1 certificate SHA-256 digest: ") }
                ?.substringAfterLast(' ')
                ?: error("apksigner did not report the signer certificate SHA-256")
        require(certificateSha256.matches(Regex("^[0-9a-f]{64}$"))) {
            "Signer certificate SHA-256 must be lowercase hexadecimal"
        }

        val sha256 =
            apk.inputStream().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        val bytes =
            (
                "{\"schemaVersion\":1,\"sourceCommit\":\"$commit\"," +
                    "\"file\":\"voboost-app.apk\",\"size\":${apk.length()}," +
                    "\"sha256\":\"$sha256\",\"packageName\":\"ru.voboost\"," +
                    "\"versionCode\":$versionCode," +
                    "\"certificateSha256\":\"$certificateSha256\"}\n"
            ).toByteArray(Charsets.UTF_8)
        val target = evidenceFile.get().asFile.toPath()
        Files.createDirectories(target.parent)
        val temporary = Files.createTempFile(target.parent, ".voboost-app-evidence.", ".tmp")
        try {
            Files.write(temporary, bytes)
            Files.move(
                temporary,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun runTool(
        executable: File,
        vararg arguments: String,
    ): String {
        require(executable.isFile) { "Missing Android build tool: ${executable.path}" }
        val output = ByteArrayOutputStream()
        val process =
            ProcessBuilder(listOf(executable.path) + arguments)
                .redirectErrorStream(true)
                .start()
        process.inputStream.use { it.copyTo(output) }
        val exitCode = process.waitFor()
        val text = output.toString(Charsets.UTF_8.name())
        require(exitCode == 0) { "${executable.name} failed ($exitCode): $text" }
        return text
    }
}

val androidBuildTools = android.sdkDirectory.resolve("build-tools/${android.buildToolsVersion}")

tasks.register<ProduceApkEvidenceTask>("apkEvidence") {
    group = "build"
    description = "Inspect the final signed APK and write non-authoritative canonical evidence"
    dependsOn(copyReleaseApk)
    apkFile.set(layout.buildDirectory.file("outputs/apk/release/voboost-app.apk"))
    aapt2File.set(androidBuildTools.resolve("aapt2"))
    apkSignerFile.set(androidBuildTools.resolve("apksigner"))
    sourceCommit.set(providers.gradleProperty("voboostSourceCommit"))
    evidenceFile.set(layout.buildDirectory.file("outputs/apk/release/voboost-app-evidence.json"))
}

fun requireProtectedChannel(channel: String) {
    require(channel != disabledChannelUrl) { "Protected packaging requires VOBOOST_CHANNEL_URL" }
    val uri = URI(channel)
    require(
        uri.scheme == "https" && !uri.host.isNullOrBlank() &&
            uri.rawUserInfo == null && uri.rawPath.endsWith("/channel.json") &&
            uri.rawQuery == null && uri.rawFragment == null,
    ) { "VOBOOST_CHANNEL_URL must be an absolute HTTPS channel.json URL" }
}

tasks.configureEach {
    if (name == "packageRelease") {
        doFirst { if (protectedPackaging) requireProtectedChannel(configuredChannelUrl) }
    }
}

val verifyProtectedChannel =
    tasks.register("verifyProtectedChannel") {
        group = "verification"
        doLast {
            val good = "https://example.invalid/release/channel.json"
            requireProtectedChannel(good)
            listOf(
                disabledChannelUrl,
                "",
                "/channel.json",
                good.replace("https:", "http:"),
                good.replace("//", "//user@"),
                good.removeSuffix(".json"),
                "$good?x",
                "$good#x",
            ).forEach {
                    invalid ->
                check(runCatching { requireProtectedChannel(invalid) }.isFailure)
            }
        }
    }

tasks.withType<Test>().configureEach {
    if (name == "testReleaseUnitTest") dependsOn(verifyProtectedChannel)
}

abstract class FilteredUnitTestAlias : DefaultTask() {
    @Option(option = "tests", description = "Test class or method pattern")
    fun includeTestsMatching(pattern: String) {
        project.tasks.named<Test>("testReleaseUnitTest").configure {
            filter.includeTestsMatching(pattern)
        }
    }
}

tasks.register<FilteredUnitTestAlias>("testUnit") {
    group = "verification"
    dependsOn("testReleaseUnitTest")
}

// Read the linked resource table and merged manifest, including library contributions.
fun auditCourier(proto: File) =
    ZipFile(proto).use { archive ->
        val root =
            archive.getInputStream(archive.getEntry("AndroidManifest.xml")).use {
                Resources.XmlNode.parseFrom(it).element
            }
        val table =
            archive.getInputStream(archive.getEntry("resources.pb")).use {
                Resources.ResourceTable.parseFrom(it)
            }
        verifyCourierManifest(root, table)

        // Mutate the parsed APK, not a second source manifest. No repackaging or signing.
        val index = root.childList.indexOfFirst { it.element.name == "application" }
        val application = root.getChild(index)
        val app = application.element

        fun rejects(changed: Resources.XmlElement.Builder) {
            val node = application.toBuilder().setElement(changed.build()).build()
            val mutated = root.toBuilder().setChild(index, node).build()
            val failure = runCatching { verifyCourierManifest(mutated, table) }.exceptionOrNull()
            check(
                failure is IllegalArgumentException,
            ) { "Manifest mutation not rejected: $failure" }
        }
        for (name in listOf("activity", "activity-alias")) {
            val extra = Resources.XmlElement.newBuilder().setName(name).build()
            rejects(
                app.toBuilder().addChild(Resources.XmlNode.newBuilder().setElement(extra).build()),
            )
        }
        app.childList.forEachIndexed { position, node ->
            if (!node.hasElement()) return@forEachIndexed
            val component = node.element
            for (key in listOf("exported", "permission", "grantUriPermissions")) {
                val attribute = component.attributeList.indexOfFirst { it.name == key }
                if (attribute < 0) continue
                val changed = component.toBuilder().removeAttribute(attribute).build()
                rejects(
                    app.toBuilder().setChild(
                        position,
                        node.toBuilder().setElement(changed).build(),
                    ),
                )
            }
        }
    }

fun verifyCourierManifest(
    root: Resources.XmlElement,
    table: Resources.ResourceTable,
) {
    fun Resources.XmlElement.children() = childList.filter { it.hasElement() }.map { it.element }

    fun Resources.XmlElement.attr(key: String) =
        attributeList.filter {
            it.namespaceUri == "http://schemas.android.com/apk/res/android" && it.name == key
        }.also { require(it.size <= 1) }.singleOrNull()

    fun Resources.XmlElement.text(key: String) =
        attr(key)?.let {
            if (it.hasCompiledItem()) {
                require(it.compiledItem.hasStr())
                it.compiledItem.str.value
            } else {
                it.value
            }
        }

    fun Resources.XmlElement.flag(
        key: String,
        default: Boolean,
    ) = attr(key)?.let {
        require(it.compiledItem.prim.hasBooleanValue())
        it.compiledItem.prim.booleanValue
    } ?: default
    require(
        root.name == "manifest" && root.attributeList.single {
            it.name == "package"
        }.value == "ru.voboost",
    )
    require(root.attr("sharedUserId") == null)
    val nodes = root.children()
    require(nodes.all { it.name in setOf("uses-sdk", "uses-permission", "queries", "application") })
    val sdk = nodes.single { it.name == "uses-sdk" }
    for (key in listOf("minSdkVersion", "targetSdkVersion")) {
        require(sdk.attr(key)?.compiledItem?.prim?.intDecimalValue == 28)
    }
    val permissions = nodes.filter { it.name == "uses-permission" }
    require(permissions.size == 4 && permissions.all { it.attr("maxSdkVersion") == null })
    require(
        permissions.map { it.text("name") }.toSet() ==
            setOf(
                "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.REQUEST_INSTALL_PACKAGES",
            ),
    )
    val app = nodes.single { it.name == "application" }

    fun Resources.XmlElement.className(): String {
        val name = requireNotNull(text("name"))
        val qualified =
            when {
                name.startsWith('.') -> "ru.voboost$name"
                '.' !in name -> "ru.voboost.$name"
                else -> name
            }
        require(qualified.startsWith("ru.voboost."))
        return qualified.removePrefix("ru.voboost.")
    }
    require(app.className() == "App" && app.flag("enabled", true) && !app.flag("allowBackup", true))
    require(!app.flag("debuggable", false) && !app.flag("usesCleartextTraffic", false))
    require(
        listOf("icon", "roundIcon", "theme", "networkSecurityConfig", "permission").none {
            app.attr(it) != null
        },
    )
    val label = requireNotNull(app.attr("label")).compiledItem.ref.id
    val pkg = table.packageList.single { it.packageId.id == label.ushr(24) }
    val type = pkg.typeList.single { it.typeId.id == (label.ushr(16) and 255) }
    val brand = type.entryList.single { it.entryId.id == (label and 65535) }
    require(type.name == "string" && brand.configValueList.any { it.config.serializedSize == 0 })
    require(brand.configValueList.all { it.value.item.str.value == "Voboost" })
    val expected =
        mapOf(
            "OtaJobService" to "service",
            "ClusterJobService" to "service",
            "ClusterWakeReceiver" to "receiver",
            "SchedulerRecoveryReceiver" to "receiver",
            "BootReceiver" to "receiver",
            "PackageReplacedReceiver" to "receiver",
            "ota.DescriptorBoundApkProvider" to "provider",
        )
    val components = app.children()
    require(
        components.size == expected.size && components.associate {
            it.className() to it.name
        } == expected,
    )
    components.forEach { component ->
        val event =
            when (component.className()) {
                "BootReceiver" -> "android.intent.action.BOOT_COMPLETED"
                "PackageReplacedReceiver" -> "android.intent.action.MY_PACKAGE_REPLACED"
                else -> null
            }
        val bound = event == null && component.name != "provider"
        require(component.flag("enabled", true) && component.flag("exported", !bound) == bound)
        require(
            component.text("permission") ==
                if (bound) "android.permission.BIND_JOB_SERVICE" else null,
        )
        require(component.attr("foregroundServiceType") == null)
        if (event == null) {
            require(component.children().isEmpty())
        } else {
            val filter = component.children().single()
            val action = filter.children().single()
            require(
                filter.name == "intent-filter" && action.name ==
                    "action" && action.text("name") == event,
            )
        }
        if (component.name == "provider") {
            require(
                component.text("authorities") == "ru.voboost.apk-share" &&
                    component.flag("grantUriPermissions", false),
            )
        }
    }
}

// Decode the final DEX tables, not disassembly or source text. The courier
// legitimately carries an artifact with role "uninstall"; distinguish method
// references from that string, and forbid the actual removal capabilities.
fun verifyCourierDex(dex: ByteArray) {
    val data = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
    require(data.getInt(0x28) == 0x12345678)
    val stringIds = data.getInt(0x3c)
    val strings =
        List(data.getInt(0x38)) { index ->
            val offset = data.getInt(stringIds + 4 * index)
            var start = offset
            // ULEB128 UTF-16 length, followed by zero-terminated MUTF-8. All
            // channel and API identifiers compared here are ASCII.
            while (dex[start++] < 0) require(start - offset < 5)
            var end = start
            while (dex[end] != 0.toByte()) end++
            String(dex, start, end - start, Charsets.UTF_8)
        }
    val typeIds = data.getInt(0x44)
    val methodIds = data.getInt(0x5c)
    val methods =
        List(data.getInt(0x58)) { index ->
            val offset = methodIds + 8 * index
            val type = data.getShort(offset).toInt() and 0xffff
            strings[data.getInt(typeIds + type * 4)] to strings[data.getInt(offset + 4)]
        }

    fun checkSurface(
        literals: List<String>,
        calls: List<Pair<String, String>>,
    ) {
        require(
            literals.none {
                it.contains("uninstall-request") || it == "android.intent.action.DELETE" ||
                    it == "android.intent.action.UNINSTALL_PACKAGE"
            },
        ) { "Courier exposes a removal request channel" }
        require(
            calls.none { (owner, method) ->
                owner.startsWith("Landroid/content/pm/") &&
                    (method.startsWith("uninstall") || method.startsWith("deletePackage"))
            },
        ) { "Courier references a package removal API" }
    }
    require(methods.isNotEmpty() && "voboost-uninstall" in strings)
    checkSurface(strings, methods)
    val requests =
        listOf(
            "/data/voboost/run/desktop-uninstall-request",
            "uninstall-request",
            "android.intent.action.DELETE",
            "android.intent.action.UNINSTALL_PACKAGE",
        )
    for (request in requests) {
        val failure = runCatching { checkSurface(strings + request, methods) }.exceptionOrNull()
        check(failure is IllegalArgumentException)
    }
    val removal = "Landroid/content/pm/PackageInstaller;" to "uninstall"
    val failure = runCatching { checkSurface(strings, methods + removal) }.exceptionOrNull()
    check(failure is IllegalArgumentException)
}

fun registerCourierAudit(
    taskName: String,
    supplied: Boolean,
) = tasks.register(taskName) {
    group = "verification"
    if (supplied) {
        dependsOn(
            "verifySuppliedApkLicenses",
            "verifySuppliedProductRoot",
        )
    } else {
        dependsOn(copyReleaseApk)
    }
    val apk =
        if (supplied) {
            layout.file(providers.gradleProperty("courierAuditApk").map { file(it) })
        } else {
            layout.buildDirectory.file("outputs/apk/release/voboost-app.apk")
        }
    val aapt = androidBuildTools.resolve("aapt2")
    val dexDump = androidBuildTools.resolve("dexdump")
    inputs.file(dexDump)
    inputs.file(aapt)
    val reportDir = if (supplied) "supplied-apk" else "apk"
    val dependencyReport = layout.buildDirectory.file("reports/$reportDir/dependency-resources.txt")
    inputs.file(apk)
    outputs.file(dependencyReport)
    doLast {
        val file = apk.get().asFile
        require(file.isFile) { "Missing ${file.path}" }
        ZipFile(file).use { zip ->
            val names = mutableSetOf<String>()
            val buffer = ByteArray(65536)
            for (entry in zip.entries()) {
                val name = entry.name
                require(
                    names.add(name) && '\\' !in name &&
                        name.removeSuffix("/").split('/').none {
                            it in setOf("", ".", "..")
                        },
                )
                if (entry.isDirectory) continue
                if (name.startsWith("assets/")) {
                    require(
                        name in
                            setOf(
                                "assets/config/release-public.pem",
                                "assets/licenses/LICENSE", "assets/licenses/LICENSE.ru.md",
                                "assets/licenses/android-jvm-NOTICES.txt",
                            ),
                    ) { "Unexpected asset: $name" }
                }
                if (name.endsWith(".dex", ignoreCase = true)) require(name == "classes.dex")
                val crc = CRC32()
                var size = 0L
                zip.getInputStream(entry).use { stream ->
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        size += count
                        crc.update(buffer, 0, count)
                    }
                }
                require(
                    size == entry.size && crc.value == entry.crc,
                ) { "Damaged APK member: $name" }
            }
            val dex = temporaryDir.resolve("classes.dex")
            zip.getInputStream(requireNotNull(zip.getEntry("classes.dex"))).use { input ->
                dex.outputStream().use { output -> input.copyTo(output) }
            }
            require(
                dex.length() > 0 && ProcessBuilder(dexDump.absolutePath, "-c", dex.path)
                    .inheritIO().start().waitFor() == 0,
            ) { "Invalid courier DEX" }
            verifyCourierDex(dex.readBytes())
            val proto = temporaryDir.resolve("linked.apk")
            val convert =
                ProcessBuilder(
                    aapt.absolutePath,
                    "convert",
                    "--output-format",
                    "proto",
                    "-o",
                    proto.path,
                    file.path,
                )
            require(convert.inheritIO().start().waitFor() == 0) { "Cannot decode APK" }
            auditCourier(proto)
            val forbidden =
                zip.entries().asSequence().map { it.name }.filter {
                    it.startsWith("assets/agents/") ||
                        (it.startsWith("assets/") && it.endsWith(".dex")) ||
                        it.endsWith("agents.json") ||
                        it.endsWith("agents.json.sig") ||
                        it.startsWith("org/bouncycastle/pqc/")
                }.toList()
            require(forbidden.isEmpty()) { "APK contains forbidden agent assets: $forbidden" }
            val attributed =
                zip.entries().asSequence().filter {
                    it.name.startsWith("okhttp3/") ||
                        it.name.startsWith("okio/") ||
                        it.name.startsWith("org/bouncycastle/") ||
                        it.name.startsWith("kotlinx/coroutines/") ||
                        it.name.startsWith("META-INF/services/") ||
                        it.name.endsWith("DebugProbesKt.bin") ||
                        it.name.contains("kotlinx-coroutines")
                }.map { "${it.name}\t${it.size}" }.sorted().toList()
            val attributedNames = attributed.map { it.substringBefore('\t') }.toSet()
            require(
                attributedNames.containsAll(
                    setOf(
                        "okhttp3/internal/publicsuffix/NOTICE",
                        "okhttp3/internal/publicsuffix/publicsuffixes.gz",
                    ),
                ) &&
                    attributedNames.all {
                        it.startsWith("okhttp3/") ||
                            it.startsWith("okio/") ||
                            it.startsWith("org/bouncycastle/") ||
                            it.startsWith("kotlinx/coroutines/") ||
                            it.startsWith("META-INF/services/") ||
                            it.startsWith("META-INF/kotlinx_coroutines_")
                    },
            ) { "Dependency resource attribution changed: $attributedNames" }
            dependencyReport.get().asFile.apply {
                parentFile.mkdirs()
                writeText(
                    attributed.joinToString(
                        "\n",
                        postfix = if (attributed.isEmpty()) "" else "\n",
                    ),
                )
            }
        }
    }
}

registerCourierAudit("verifyApkInventory", false)
registerCourierAudit("verifySuppliedApkInventory", true)

fun registerProductRootAudit(
    taskName: String,
    supplied: Boolean,
) = tasks.register(taskName) {
    group = "verification"
    if (!supplied) dependsOn(copyReleaseApk)
    val apk =
        if (supplied) {
            layout.file(providers.gradleProperty("courierAuditApk").map { file(it) })
        } else {
            layout.buildDirectory.file("outputs/apk/release/voboost-app.apk")
        }
    val expected = embeddedProductPublicKeyPem ?: file("src/main/assets/config/release-public.pem")
    inputs.file(apk)
    inputs.file(expected)
    doLast {
        val expectedRaw = ed25519RawRoot(expected.readBytes())
        val packaged =
            ZipFile(apk.get().asFile).use { zip ->
                val entry = requireNotNull(zip.getEntry("assets/config/release-public.pem"))
                zip.getInputStream(entry).use { it.readBytes() }
            }
        require(ed25519RawRoot(packaged).contentEquals(expectedRaw)) {
            "Packaged product release-catalog root differs from explicit input"
        }
    }
}

registerProductRootAudit("verifyPackagedProductRoot", false)
registerProductRootAudit("verifySuppliedProductRoot", true)

tasks.named("check") { dependsOn("testLicenseContract") }
tasks.register("buildRelease") {
    group = "build"
    dependsOn("verifyApkInventory", "verifyPackagedProductRoot", "verifyPackagedLicenses")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    compileOnly("org.json:json:20231013")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    testImplementation("org.mockito:mockito-core:5.8.0")
    testImplementation("org.mockito:mockito-inline:5.2.0")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
