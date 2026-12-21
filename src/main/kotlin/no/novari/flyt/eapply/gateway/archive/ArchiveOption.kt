package no.novari.flyt.eapply.gateway.archive

import io.swagger.v3.oas.annotations.media.Schema

data class ArchiveOption(
    @field:Schema(description = "FINT system ID as a string. Submit it as the selected value.")
    val id: String,
    @field:Schema(description = "Label to display in eApply.")
    val displayName: String,
)

data class SkjermingshjemmelOption(
    @field:Schema(description = "FINT system ID for the code list entry, as a string.")
    val technicalId: String,
    @field:Schema(description = "Functional legal ground code. Submit it as the selected value.")
    val functionalId: String,
    @field:Schema(description = "Label to display in eApply.")
    val displayName: String,
)
