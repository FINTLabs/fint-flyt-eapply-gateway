package no.novari.flyt.eapply.gateway.archive

import io.swagger.v3.oas.annotations.media.Schema

data class ArchiveOption(
    @field:Schema(description = "Full FINT system ID link to submit as the selected value.")
    val id: String,
    @field:Schema(description = "Label to display in eApply.")
    val displayName: String,
)

data class SkjermingshjemmelOption(
    @field:Schema(description = "Original FINT system ID link for the code list entry.")
    val technicalId: String,
    @field:Schema(description = "Full FINT link with the functional code after /systemid/. Submit the entire value.")
    val functionalId: String,
    @field:Schema(description = "Label to display in eApply.")
    val displayName: String,
)
