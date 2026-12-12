package com.stefanovazzoler.pocketeer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestPrivacyTest {

    private fun locateManifest(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")
    }

    @Test
    fun manifestHasMinimalPermissionsAndNoBackup() {
        val manifestFile = locateManifest()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifestFile)
        doc.documentElement.normalize()

        val permissions = mutableListOf<String>()
        val permNodes = doc.getElementsByTagName("uses-permission")
        for (i in 0 until permNodes.length) {
            val attrs = permNodes.item(i).attributes
            val name = attrs.getNamedItem("android:name")?.nodeValue
            if (name != null) {
                permissions.add(name)
                if (name == "android.permission.BLUETOOTH") {
                    assertEquals(
                        "30",
                        attrs.getNamedItem("android:maxSdkVersion")?.nodeValue,
                    )
                }
            }
        }

        assertEquals(
            setOf(
                "android.permission.BLUETOOTH_CONNECT",
                "android.permission.BLUETOOTH",
            ),
            permissions.toSet(),
        )
        assertFalse(permissions.contains("android.permission.INTERNET"))
        assertFalse(permissions.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertFalse(permissions.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(permissions.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertFalse(permissions.contains("android.permission.BLUETOOTH_SCAN"))

        val appNode = doc.getElementsByTagName("application").item(0)
        val allowBackup = appNode.attributes.getNamedItem("android:allowBackup")?.nodeValue
        assertTrue(allowBackup == "false")
    }
}
