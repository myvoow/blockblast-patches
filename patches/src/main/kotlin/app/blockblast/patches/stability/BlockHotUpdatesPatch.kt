/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.stability

import app.blockblast.patches.network.enableBlockList
import app.blockblast.patches.network.networkBlockerPatch
import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val blockHotUpdatesPatch = bytecodePatch(
    name = "Block hot updates",
    description = "Blocks silent remote JavaScript hot-updates and remote trait downloads so server-pushed " +
        "bundles cannot break patches or stall startup.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch, networkBlockerPatch)

    execute {
        enableModFlag("blockHotUpdates")
        enableBlockList("blockHotUpdates")
    }
}
