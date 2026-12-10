/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.patches.annoyances

import app.blockblast.patches.shared.Constants.COMPATIBILITY_BLOCK_BLAST
import app.blockblast.patches.shared.enableModFlag
import app.blockblast.patches.shared.modRuntimePatch
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val disableNagPopupsPatch = bytecodePatch(
    name = "Disable nag popups",
    description = "Blocks rate-us / Play Store review prompts, More Games promotional popups and local " +
        "push-notification scheduling nags.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch)

    execute {
        enableModFlag("disablePopups")
    }
}
