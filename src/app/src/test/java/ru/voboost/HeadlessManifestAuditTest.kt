package ru.voboost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.voboost.ota.ApkInstallerContract
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

class HeadlessManifestAuditTest {
    @Test
    fun apkInstallerContractMatchesSupportedStructuralSurface() {
        val fixtureStream =
            checkNotNull(javaClass.getResourceAsStream(OEM_INSTALLER_FIXTURE)) {
                "Missing PackageInstaller contract fixture"
            }
        val fixture = fixtureStream.use(::readInstallerContract)

        assertEquals(ApkInstallerContract.TRUSTED_PACKAGE, fixture.packageName)
        assertEquals(ApkInstallerContract.TRUSTED_ACTIVITY, fixture.activityName)
        assertTrue(fixture.exported)
        assertTrue(fixture.actions.contains("android.intent.action.INSTALL_PACKAGE"))
        assertTrue(fixture.schemes.contains("content"))
        assertTrue(fixture.mimeTypes.contains("application/vnd.android.package-archive"))
    }

    @Test
    fun supportedSettingsFixtureDeclaresSystemUid() {
        val fixtureStream =
            checkNotNull(javaClass.getResourceAsStream(OEM_PERMISSION_FIXTURE)) {
                "Missing Settings system-UID contract fixture"
            }
        val fixture = fixtureStream.use(::readPermissionContract)

        assertEquals("com.qinggan.app.setting", fixture.packageName)
        assertEquals("android.uid.system", fixture.sharedUserId)
    }

    private fun readPermissionContract(input: InputStream): PermissionContract {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(input)
        val root = document.documentElement
        return PermissionContract(
            packageName = root.getAttribute("package"),
            sharedUserId = root.getAttributeNS(ANDROID_NAMESPACE, "sharedUserId"),
        )
    }

    private fun readInstallerContract(input: InputStream): InstallerContract {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(input)
        val root = document.documentElement
        val activities = document.getElementsByTagName("activity")
        val activity =
            (0 until activities.length)
                .map(activities::item)
                .single {
                    it.attributes.getNamedItemNS(ANDROID_NAMESPACE, "name").nodeValue ==
                        ApkInstallerContract.TRUSTED_ACTIVITY
                }
        val descendants = activity.childNodes
        val actions = mutableSetOf<String>()
        val schemes = mutableSetOf<String>()
        val mimeTypes = mutableSetOf<String>()
        repeat(descendants.length) { filterIndex ->
            val filter = descendants.item(filterIndex)
            val children = filter.childNodes
            repeat(children.length) { childIndex ->
                val child = children.item(childIndex)
                when (child.nodeName) {
                    "action" ->
                        actions +=
                            child.attributes
                                .getNamedItemNS(ANDROID_NAMESPACE, "name")
                                .nodeValue
                    "data" -> {
                        child.attributes.getNamedItemNS(ANDROID_NAMESPACE, "scheme")
                            ?.nodeValue?.let(schemes::add)
                        child.attributes.getNamedItemNS(ANDROID_NAMESPACE, "mimeType")
                            ?.nodeValue?.let(mimeTypes::add)
                    }
                }
            }
        }
        return InstallerContract(
            packageName = root.getAttribute("package"),
            activityName =
                activity.attributes.getNamedItemNS(ANDROID_NAMESPACE, "name").nodeValue,
            exported =
                activity.attributes
                    .getNamedItemNS(ANDROID_NAMESPACE, "exported")
                    .nodeValue == "true",
            actions = actions,
            schemes = schemes,
            mimeTypes = mimeTypes,
        )
    }

    private data class PermissionContract(
        val packageName: String,
        val sharedUserId: String,
    )

    private data class InstallerContract(
        val packageName: String,
        val activityName: String,
        val exported: Boolean,
        val actions: Set<String>,
        val schemes: Set<String>,
        val mimeTypes: Set<String>,
    )

    companion object {
        private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
        private const val OEM_PERMISSION_FIXTURE = "/oem/settings-system-uid-contract.xml"
        private const val OEM_INSTALLER_FIXTURE = "/oem/package-installer-contract.xml"
    }
}
