/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.privacy

import app.blockblast.patches.network.enableBlockList
import app.blockblast.patches.network.networkBlockerPatch
import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val offlineModePatch = bytecodePatch(
    name = "Offline mode",
    description = "Makes the game 100% offline by blocking all outgoing Java (URLConnection, OkHttp DNS) " +
        "and Cocos JS (XMLHttpRequest, fetch, Http) network requests while keeping local gameplay working.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch, networkBlockerPatch)

    execute {
        enableModFlag("offlineMode")
        enableBlockList("blockAll")
    }
}
