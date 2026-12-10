/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.gameplay

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val boardToolsPatch = bytecodePatch(
    name = "Board tools",
    description = "Adds live Reroll pieces and Clear board rescue buttons to the hidden panel " +
        "(tap the top right corner 5 times within 2 seconds to open it). Works in Classic, Adventure and MergeBlocks.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("boardTools")
    }
}
