/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.display

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val unlockHighFpsPatch = bytecodePatch(
    name = "Unlock high FPS",
    description = "Matches the Cocos engine frame rate to your display refresh rate (up to 120 FPS), " +
        "disables low-device FPS throttling and prevents automatic resolution downscaling.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("highFps")
    }
}
