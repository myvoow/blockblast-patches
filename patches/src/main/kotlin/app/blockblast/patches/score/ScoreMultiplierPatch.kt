/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.score

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val scoreMultiplierPatch = bytecodePatch(
    name = "Score multiplier",
    description = "Adds a hidden panel to multiply the points you score (x1 by default). " +
        "Tap the top right corner of the screen 5 times within 2 seconds to open it. " +
        "The multiplier is saved and the best score is kept from the multiplied score.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("scoreMultiplier")
    }
}
