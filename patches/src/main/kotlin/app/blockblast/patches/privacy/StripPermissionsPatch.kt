/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.privacy

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

/** Invasive or unnecessary permissions requested by Block Blast that the game does not need to play. */
private val UNNEEDED_PERMISSIONS = setOf(
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_ADVERTISE",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "com.samsung.android.mapsagent.permission.READ_APP_INFO",
    "com.huawei.appmarket.service.commondata.permission.GET_COMMON_DATA",
    "com.vivo.notification.permission.BADGE_ICON",
    "com.sec.android.provider.badge.permission.READ",
    "com.sec.android.provider.badge.permission.WRITE",
)

@Suppress("unused")
val stripPermissionsPatch = resourcePatch(
    name = "Strip unnecessary permissions",
    description = "Removes intrusive and unneeded permissions from the manifest: Bluetooth scan/connect/advertise, " +
        "push notifications, external storage write, notification badges and OEM app-info queries.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    execute {
        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            val permissions = manifest.getElementsByTagName("uses-permission")
            (0 until permissions.length).map { permissions.item(it) as Element }
                .filter { it.getAttributeNS(ANDROID_NS, "name") in UNNEEDED_PERMISSIONS }
                .forEach { it.parentNode.removeChild(it) }
        }
    }
}
