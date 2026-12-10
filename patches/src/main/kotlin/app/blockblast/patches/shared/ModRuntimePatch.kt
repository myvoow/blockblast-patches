/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.shared

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.Constants.EXTENSION
import app.blockblast.patches.shared.Constants.MOD_FLAGS_CLASS
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import org.w3c.dom.Element

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private const val INIT_PROVIDER = "app.blockblast.extension.ModInit"

/** Declares the provider that starts the extension when the app starts. */
internal val initProviderPatch = resourcePatch {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    execute {
        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            val packageName = manifest.getAttribute("package")
            val application = manifest.getElementsByTagName("application").item(0) as Element

            val providers = application.getElementsByTagName("provider")
            val present = (0 until providers.length).any {
                (providers.item(it) as Element).getAttributeNS(ANDROID_NS, "name") == INIT_PROVIDER
            }
            if (present) return@use

            document.createElement("provider").apply {
                setAttributeNS(ANDROID_NS, "android:name", INIT_PROVIDER)
                setAttributeNS(ANDROID_NS, "android:authorities", "$packageName.blockblastpatches")
                setAttributeNS(ANDROID_NS, "android:exported", "false")
                application.appendChild(this)
            }
        }
    }
}

/** Shared dependency for patches that hook the running game via {@code ModInit} / {@code ScoreMod}. */
internal val modRuntimePatch = bytecodePatch {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(initProviderPatch)
    extendWith(EXTENSION)

    execute { }
}

/** Replaces the static boolean getter [flag] in {@code ModFlags} with {@code return true}. */
internal fun BytecodePatchContext.enableModFlag(flag: String) {
    mutableClassDefBy(MOD_FLAGS_CLASS).methods.first { it.name == flag }.returnEarly(true)
}
