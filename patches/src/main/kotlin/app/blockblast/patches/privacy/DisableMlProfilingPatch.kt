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
val disableMlProfilingPatch = bytecodePatch(
    name = "Disable ML profiling",
    description = "Disables on-device XGBoost / LightGBM retention and eCPM profiling models and blocks " +
        "remote AI inference endpoints to save CPU/battery and reduce behavioral tracking.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BLOCK_BLAST)

    dependsOn(modRuntimePatch, networkBlockerPatch)

    execute {
        enableModFlag("disableMlProfiling")
        enableBlockList("blockMlProfiling")
    }
}
