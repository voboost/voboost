package ru.voboost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Beta1UnsignedAdapterTest {
    @get:Rule val folder = TemporaryFolder()

    private fun prepare(
        mode: String,
        rejected: String? = null,
    ): Int {
        val root = folder.newFolder()
        val script =
            File(
                "scripts/prepare-beta1-unsigned.sh",
            ).copyTo(root.resolve("scripts/prepare-beta1-unsigned.sh"))
        val output = root.resolve("output.apk")
        val marker = root.resolve("marker").apply { writeText("fixture") }
        root.resolve("build-tools/34.0.0/lib/apksigner.jar").apply {
            parentFile.mkdirs()
            createNewFile()
        }

        fun stub(
            name: String,
            body: String,
        ) {
            root.resolve(name).apply {
                writeText("#!/bin/sh\nset -eu\n$body\n")
                check(setExecutable(true))
            }
        }
        stub(
            "gradlew",
            """
            mkdir -p build/outputs/apk/release
            echo build >> calls
            value=fixture
            if [ "$mode" = drift ]; then value=${'$'}(wc -l < calls); fi
            echo "${'$'}value" > build/outputs/apk/release/voboost-app.apk
            """.trimIndent(),
        )
        stub("unzip", "[ '$mode' != corrupt ]")
        stub("java", "echo verify >> calls; [ '$mode' != failure ] && [ '$mode' != signed ]")
        val process = ProcessBuilder("/bin/bash", script.path, output.path).directory(folder.root)
        process.environment().apply {
            clear()
            put("PATH", "${root.path}:/bin:/usr/bin")
            put("TMPDIR", root.path)
            put("ANDROID_HOME", root.path)
            put("VOBOOST_EMBEDDED_PRODUCT_PUBLIC_KEY_PEM", marker.path)
            if (rejected != null) put(rejected, "marker")
        }
        val status =
            process.redirectErrorStream(true).start().run {
                inputStream.use { it.readBytes() }
                waitFor()
            }
        if (rejected != null) assertFalse(root.resolve("calls").exists())
        if (status == 0) {
            assertEquals(
                listOf("build", "verify", "build", "verify"),
                root.resolve("calls").readLines(),
            )
            assertEquals("fixture\n", output.readText())
        } else {
            assertFalse(output.exists())
        }
        return status
    }

    @Test
    fun publishesOnlyAfterTwoMatchingVerifiedOutputs() {
        assertEquals(0, prepare("ok"))
        for (mode in listOf(
            "failure",
            "signed",
            "corrupt",
            "drift",
        )) assertNotEquals(0, prepare(mode))
    }

    @Test
    fun rejectsSigningAndDebugMarkersBeforeBuild() {
        for (name in listOf(
            "KEYSTORE_PASSWORD",
            "VOBOOST_ANDROID_KEYSTORE_BASE64",
            "ORG_GRADLE_PROJECT_debuggable",
        )) {
            assertEquals(2, prepare("ok", name))
        }
    }
}
