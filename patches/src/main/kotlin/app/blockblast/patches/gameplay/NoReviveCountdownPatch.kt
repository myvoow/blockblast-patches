/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.gameplay

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val noReviveCountdownPatch = bytecodePatch(
    name = "No revive countdown",
    description = "Stops the 5-second revive timer from auto-closing and ending your run when you do not tap in time. " +
        "You can still tap Revive or Close whenever you want.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("noReviveCountdown")
    }
}
