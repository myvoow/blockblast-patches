/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.gameplay

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val earlyClearBonusPatch = bytecodePatch(
    name = "Early board-clear bonus",
    description = "Unlocks the +300 All-Clear (empty board) bonus and splash animation starting from move 1 " +
        "instead of locking it behind round 6.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("earlyClearBonus")
    }
}
