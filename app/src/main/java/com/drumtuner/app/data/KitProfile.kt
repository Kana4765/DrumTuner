package com.drumtuner.app.data

import com.drumtuner.app.tuning.BandKey
import com.drumtuner.app.tuning.DrumAcoustics
import com.drumtuner.app.tuning.Shell
import com.drumtuner.app.tuning.TuningStyle

/** A saved drum-kit profile: an ordered, dynamic list of shells + band key + tuning style. */
data class KitProfile(
    val id: String,
    val name: String,
    val shells: List<Shell> = DrumAcoustics.defaultShells(),
    val key: BandKey = BandKey.E_MINOR,
    val style: TuningStyle = TuningStyle.PUNCHY,
) {
    fun shell(shellId: String): Shell? = shells.firstOrNull { it.id == shellId }

    fun withShell(updated: Shell): KitProfile =
        copy(shells = shells.map { if (it.id == updated.id) updated else it })

    /** At least one shell, and shell ids unique within the kit. */
    fun normalized(): KitProfile {
        val list = shells.ifEmpty { DrumAcoustics.defaultShells() }
        val seen = mutableSetOf<String>()
        val unique = list.map { s ->
            var id = s.id.ifBlank { "shell" }
            var n = 2
            while (id in seen) id = "${s.id}-${n++}"
            seen += id
            if (id == s.id) s else s.copy(id = id)
        }
        return if (unique == shells) this else copy(shells = unique)
    }
}
