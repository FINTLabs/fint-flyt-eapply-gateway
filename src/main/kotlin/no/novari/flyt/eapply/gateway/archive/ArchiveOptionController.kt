package no.novari.flyt.eapply.gateway.archive

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import no.novari.flyt.eapply.gateway.OPEN_API_BEARER_AUTH_SCHEME
import no.novari.flyt.security.UrlPaths.EXTERNAL_API
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(
    name = "Archive options",
    description = "Retrieve Noark resources and archive code lists for the customer's organisation.",
)
@SecurityRequirement(name = OPEN_API_BEARER_AUTH_SCHEME)
@ApiResponse(
    responseCode = "401",
    description = "Missing or invalid bearer token, or a token from another client.",
    content = [Content()],
)
@ApiResponse(
    responseCode = "503",
    description = "The archive resources for this list are still loading. Retry the request later.",
    content = [Content()],
)
@RestController
@RequestMapping("$EXTERNAL_API/eapply", produces = [MediaType.APPLICATION_JSON_VALUE])
class ArchiveOptionController(
    private val options: ArchiveOptionService,
) {
    @Operation(
        summary = "List administrative units",
        description =
            "Send the selected `id` as `elements[].value` when submitting an instance. " +
                "Use the field ID from the eApply form definition as `elements[].id`, " +
                "for example `Case.AdministrativeUnit`.",
    )
    @ApiResponse(
        responseCode = "200",
        description = "Available administrative units. Returns an empty list when none are available.",
        content = [
            Content(
                array = ArraySchema(schema = Schema(implementation = ArchiveOption::class)),
                examples = [ExampleObject(value = ADMINISTRATIV_ENHET_EXAMPLE)],
            ),
        ],
    )
    @GetMapping("/noark/administrativenhet")
    fun getAdministrativEnhetOptions(): List<ArchiveOption> = options.getAdministrativEnhetOptions()

    @Operation(
        summary = "List access restrictions",
        description =
            "Send the selected `id` as `elements[].value` when submitting an instance. " +
                "Use the field ID from the eApply form definition as `elements[].id`, " +
                "for example `Case.AccessRestriction`.",
    )
    @ApiResponse(
        responseCode = "200",
        description = "Available access restrictions. Returns an empty list when none are available.",
        content = [
            Content(
                array = ArraySchema(schema = Schema(implementation = ArchiveOption::class)),
                examples = [ExampleObject(value = TILGANGSRESTRIKSJON_EXAMPLE)],
            ),
        ],
    )
    @GetMapping("/kodeverk/tilgangsrestriksjon")
    fun getTilgangsrestriksjonOptions(): List<ArchiveOption> = options.getTilgangsrestriksjonOptions()

    @Operation(
        summary = "List legal grounds for shielding",
        description =
            "Send the entire `functionalId` as `elements[].value` when submitting an instance. " +
                "Use the field ID from the eApply form definition as `elements[].id`. " +
                "Flyt can use the legal ground code after `/systemid/` to set the archive value.\n\n" +
                "Example instance element\n\n```json\n$SKJERMINGSHJEMMEL_INSTANCE_ELEMENT_EXAMPLE\n```",
    )
    @ApiResponse(
        responseCode = "200",
        description = "Available legal grounds for shielding. Returns an empty list when none are available.",
        content = [
            Content(
                array = ArraySchema(schema = Schema(implementation = SkjermingshjemmelOption::class)),
                examples = [ExampleObject(value = SKJERMINGSHJEMMEL_EXAMPLE)],
            ),
        ],
    )
    @GetMapping("/kodeverk/skjermingshjemmel")
    fun getSkjermingshjemmelOptions(): List<SkjermingshjemmelOption> = options.getSkjermingshjemmelOptions()

    private companion object {
        private const val SKJERMINGSHJEMMEL_SYSTEM_ID =
            "https://api.felleskomponent.no/arkiv/kodeverk/skjermingshjemmel/systemid"
        private const val HJEMMELSKODE = "Offl. § 24 tredje ledd"
        private const val HJEMMELSNAVN = "$HJEMMELSKODE (opplysninger for å unngå straffbare handlinger)"

        private const val ADMINISTRATIV_ENHET_EXAMPLE =
            """
            [
              {
                "id": "https://api.felleskomponent.no/arkiv/noark/administrativenhet/systemid/200193",
                "displayName": "Tannlegevakt #200193"
              }
            ]
            """

        private const val TILGANGSRESTRIKSJON_EXAMPLE =
            """
            [
              {
                "id": "https://api.felleskomponent.no/arkiv/kodeverk/tilgangsrestriksjon/systemid/200004",
                "displayName": "[SPO] Sensitivt persondokument #200004"
              }
            ]
            """

        private const val SKJERMINGSHJEMMEL_EXAMPLE =
            """
            [
              {
                "technicalId": "$SKJERMINGSHJEMMEL_SYSTEM_ID/200002",
                "functionalId": "$SKJERMINGSHJEMMEL_SYSTEM_ID/$HJEMMELSKODE",
                "displayName": "[$HJEMMELSKODE] $HJEMMELSNAVN #200002"
              }
            ]
            """

        private const val SKJERMINGSHJEMMEL_INSTANCE_ELEMENT_EXAMPLE =
            """{"id": "Case.ExemptionBasis", "value": "$SKJERMINGSHJEMMEL_SYSTEM_ID/$HJEMMELSKODE"}"""
    }
}
