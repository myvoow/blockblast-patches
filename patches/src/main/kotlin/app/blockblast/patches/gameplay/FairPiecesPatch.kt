/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.gameplay

import app.blockblast.patches.network.enableBlockList
import app.blockblast.patches.network.networkBlockerPatch
import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val fairPiecesPatch = bytecodePatch(
    name = "Fair pieces",
    description = "Disables rigged difficulty and lethal puzzle deal algorithms (Puzzle100, PuzzleTime, LaneScheme " +
        "and server-side hard piece recommendations) so trays use standard fair random pieces across Classic, " +
        "Adventure and MergeBlocks.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch, networkBlockerPatch)

    execute {
        enableModFlag("fairPieces")
        enableBlockList("blockRiggedAlgo")
    }
}
