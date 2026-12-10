/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.gameplay

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val unlimitedRevivesPatch = bytecodePatch(
    name = "Unlimited revives",
    description = "Removes the 1-revive-per-game cap, minimum score/time thresholds and A/B revive blocks " +
        "in Classic, Adventure and MergeBlocks. Combine with Remove ads for instant ad-free revives.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("unlimitedRevives")
    }
}
