package no.novari.flyt.eapply.gateway.instance

import no.novari.fint.model.felles.kompleksedatatyper.Identifikator
import no.novari.fint.model.felles.kompleksedatatyper.Kontaktinformasjon
import no.novari.fint.model.resource.Link
import no.novari.fint.model.resource.administrasjon.personal.PersonalressursResource
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import no.novari.flyt.cache.FlytCache
import no.novari.flyt.eapply.gateway.instance.model.EapplyInstance
import no.novari.flyt.eapply.gateway.instance.model.EapplyInstanceElement
import no.novari.flyt.eapply.gateway.instance.model.EapplyInstanceMetadata
import no.novari.flyt.gateway.instance.exception.AbstractInstanceRejectedException
import no.novari.flyt.gateway.instance.exception.MultipartFileReferenceException
import no.novari.flyt.gateway.instance.model.MultipartFileReference
import no.novari.flyt.gateway.instance.model.instance.InstanceObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.MediaType
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.UUID

class EapplyInstanceMapperTest {
    private val objectMapper = jacksonObjectMapper()
    private val personalressursCache: FlytCache<String, PersonalressursResource> = mock()
    private val arkivressursCache: FlytCache<String, ArkivressursResource> = mock()
    private val mapper = EapplyInstanceMapper(ResourceRepository(personalressursCache, arkivressursCache))

    @Test
    fun `maps responsible email via linked personal resource to archive resource self link`() {
        val email = "  RESPONSIBLE@example.org  "
        val archiveHref = "https://api.example.org/arkivressurs/42"
        val personalressurs =
            PersonalressursResource().apply {
                kontaktinformasjon = Kontaktinformasjon().apply { epostadresse = "responsible@example.org" }
                brukernavn = Identifikator().apply { identifikatorverdi = "caseworker" }
            }
        val otherArkivressurs =
            ArkivressursResource().apply {
                addPersonalressurs(Link("https://api.example.org/personalressurs/another-caseworker"))
                addSelf(Link("https://api.example.org/arkivressurs/43"))
            }
        val arkivressurs =
            ArkivressursResource().apply {
                addPersonalressurs(Link("https://api.example.org/personalressurs/brukernavn/CASEWORKER"))
                addSelf(Link(archiveHref))
            }
        `when`(personalressursCache.distinctValues()).thenReturn(listOf(personalressurs))
        `when`(arkivressursCache.distinctValues()).thenReturn(listOf(otherArkivressurs, arkivressurs))

        val instance = EapplyInstance(elements = listOf(element("Case.ResponsibleEmail", email)))
        val result = mapper.map(99L, instance) { error("Unexpected file") }

        assertEquals(mapOf("Case.ResponsibleEmail" to email, "saksansvarlig" to archiveHref), result.valuePerKey)
    }

    @Test
    fun `rejects unresolved responsible email before persisting files`() {
        val instance =
            EapplyInstance(
                elements =
                    listOf(
                        element("MainDocument", mapOf("partName" to "mainDocument")),
                        element("Case.ResponsibleEmail", "unknown@example.org"),
                    ),
            )

        val error =
            assertThrows(AbstractInstanceRejectedException::class.java) {
                mapper.map(99L, instance) { error("Unexpected file") }
            }

        assertEquals("No archive resource found for Case.ResponsibleEmail", error.message)
    }

    @Test
    fun `rejects multiple values for responsible email`() {
        assertInvalidResponsibleEmail(
            element("Case.ResponsibleEmail", "first@example.org"),
            element("Case.ResponsibleEmail", "second@example.org"),
        )
    }

    @Test
    fun `rejects non-text responsible email`() {
        assertInvalidResponsibleEmail(element("Case.ResponsibleEmail", 42))
    }

    @Test
    fun `omits archive resource when responsible email is blank`() {
        val instance =
            EapplyInstance(
                elements = listOf(element("Case.ResponsibleEmail", " "), element("saksansvarlig", "client-provided")),
            )

        val result = mapper.map(99L, instance) { error("Unexpected file") }

        assertEquals(mapOf("Case.ResponsibleEmail" to " "), result.valuePerKey)
    }

    @Test
    fun `forwards archive selection links under the configured eApply field IDs`() {
        val values =
            mapOf(
                "Case.AdministrativeUnit" to
                    "https://api.felleskomponent.no/arkiv/noark/administrativenhet/systemid/200193",
                "Case.AccessRestriction" to
                    "https://api.felleskomponent.no/arkiv/kodeverk/tilgangsrestriksjon/systemid/200004",
                "Case.ExemptionBasis" to
                    "https://api.felleskomponent.no/arkiv/kodeverk/skjermingshjemmel/systemid/Offl. § 24 tredje ledd",
            )
        val instance = EapplyInstance(elements = values.map { (key, value) -> element(key, value) })

        val result = mapper.map(99L, instance) { error("Unexpected file") }

        assertEquals(values, result.valuePerKey)
    }

    @Test
    fun `maps case instance values to instance object`() {
        val instance =
            EapplyInstance(
                metadata =
                    EapplyInstanceMetadata(
                        formId = "eapply-case-1234",
                        instanceId = "100401",
                    ),
                elements =
                    listOf(
                        element("Case.Title", "Soknad om redusert foreldrebetaling"),
                        element("Case.Type", "Barnehage"),
                        element("Applicant.Name", "Ola Normann"),
                        element("Applicant.NationalIdentityNumber", "00000000000"),
                    ),
            )

        val result =
            mapper.map(
                sourceApplicationId = 99L,
                incomingInstance = instance,
                persistFile = { error("No files should be persisted for case instances") },
            )

        assertEquals(
            InstanceObject(
                valuePerKey =
                    mapOf(
                        "Case.Title" to "Soknad om redusert foreldrebetaling",
                        "Case.Type" to "Barnehage",
                        "Applicant.Name" to "Ola Normann",
                        "Applicant.NationalIdentityNumber" to "00000000000",
                    ),
            ),
            result,
        )
    }

    @Test
    fun `rejects a file reference whose partName is not text`() {
        val instance =
            EapplyInstance(
                metadata = EapplyInstanceMetadata(formId = "eapply-journalpost-1234", instanceId = "100402"),
                elements = listOf(element("MainDocument", mapOf("partName" to mapOf("name" to "mainDocument")))),
            )

        val exception =
            assertThrows<MultipartFileReferenceException> {
                mapper.map(sourceApplicationId = 99L, incomingInstance = instance, persistFile = { UUID.randomUUID() })
            }
        assertEquals("partName must not be blank", exception.message)
    }

    @Test
    fun `maps journalpost multipart file values to multipart file references`() {
        val persistedFileReferences = mutableListOf<MultipartFileReference>()
        val instance =
            EapplyInstance(
                metadata =
                    EapplyInstanceMetadata(
                        formId = "eapply-journalpost-1234",
                        instanceId = "100402",
                    ),
                elements =
                    listOf(
                        element("Case.CaseNumber", "2025/12345"),
                        element("Journalpost.Title", "Soknad om redusert foreldrebetaling"),
                        element("Journalpost.Type", "INNGAENDE"),
                        element(
                            "MainDocument",
                            multipartFileValue(
                                fileName = "soknad.pdf",
                                mediaType = "application/pdf",
                                partName = "mainDocument",
                                originalFilename = "soknad.pdf",
                            ),
                        ),
                        element(
                            "Attachments",
                            listOf(
                                multipartFileValue(
                                    fileName = "inntektsdokumentasjon.pdf",
                                    mediaType = "application/pdf",
                                    partName = "attachments",
                                    originalFilename = "inntektsdokumentasjon.pdf",
                                ),
                                multipartFileValue(
                                    fileName = "arbeidskontrakt.pdf",
                                    mediaType = "application/pdf",
                                    partName = "attachments",
                                    originalFilename = "arbeidskontrakt.pdf",
                                ),
                            ),
                        ),
                    ),
            )

        val result =
            mapper.map(
                sourceApplicationId = 99L,
                incomingInstance = instance,
                persistFile = { fileReference ->
                    persistedFileReferences += fileReference
                    when (fileReference.fileName) {
                        "soknad.pdf" -> UUID.fromString("391e9177-2790-469a-9f42-c8042731bc55")
                        "inntektsdokumentasjon.pdf" -> UUID.fromString("dab3ecc8-2901-46f0-9553-2fbc3e71ae9e")
                        "arbeidskontrakt.pdf" -> UUID.fromString("5a15e2dd-29a7-41ac-a635-f4ab41d10d18")
                        else -> error("Unexpected file reference: $fileReference")
                    }
                },
            )

        assertEquals(
            InstanceObject(
                valuePerKey =
                    mapOf(
                        "Case.CaseNumber" to "2025/12345",
                        "Journalpost.Title" to "Soknad om redusert foreldrebetaling",
                        "Journalpost.Type" to "INNGAENDE",
                        "MainDocument.fileName" to "soknad.pdf",
                        "MainDocument.mediaType" to "application/pdf",
                        "MainDocument.file" to "391e9177-2790-469a-9f42-c8042731bc55",
                    ),
                objectCollectionPerKey =
                    mutableMapOf(
                        "Attachments" to
                            listOf(
                                InstanceObject(
                                    valuePerKey =
                                        mapOf(
                                            "fileName" to "inntektsdokumentasjon.pdf",
                                            "mediaType" to "application/pdf",
                                            "file" to "dab3ecc8-2901-46f0-9553-2fbc3e71ae9e",
                                        ),
                                ),
                                InstanceObject(
                                    valuePerKey =
                                        mapOf(
                                            "fileName" to "arbeidskontrakt.pdf",
                                            "mediaType" to "application/pdf",
                                            "file" to "5a15e2dd-29a7-41ac-a635-f4ab41d10d18",
                                        ),
                                ),
                            ),
                    ),
            ),
            result,
        )

        assertEquals(
            listOf(
                MultipartFileReference(
                    partName = "mainDocument",
                    fileName = "soknad.pdf",
                    originalFilename = "soknad.pdf",
                    type = MediaType.APPLICATION_PDF,
                ),
                MultipartFileReference(
                    partName = "attachments",
                    fileName = "inntektsdokumentasjon.pdf",
                    originalFilename = "inntektsdokumentasjon.pdf",
                    type = MediaType.APPLICATION_PDF,
                ),
                MultipartFileReference(
                    partName = "attachments",
                    fileName = "arbeidskontrakt.pdf",
                    originalFilename = "arbeidskontrakt.pdf",
                    type = MediaType.APPLICATION_PDF,
                ),
            ),
            persistedFileReferences,
        )
    }

    private fun assertInvalidResponsibleEmail(vararg elements: EapplyInstanceElement) {
        val instance = EapplyInstance(elements = elements.toList())
        val error =
            assertThrows(AbstractInstanceRejectedException::class.java) {
                mapper.map(99L, instance) { error("Unexpected file") }
            }

        assertEquals("Case.ResponsibleEmail must contain a single email address", error.message)
        verifyNoInteractions(personalressursCache, arkivressursCache)
    }

    private fun element(
        id: String,
        value: Any?,
    ): EapplyInstanceElement {
        return EapplyInstanceElement(
            id = id,
            value = value.toJsonNode(),
        )
    }

    private fun Any?.toJsonNode(): JsonNode? {
        return objectMapper.valueToTree(this)
    }

    private fun multipartFileValue(
        fileName: String,
        mediaType: String,
        partName: String,
        originalFilename: String,
    ): Map<String, String> {
        return mapOf(
            "fileName" to fileName,
            "mediaType" to mediaType,
            "partName" to partName,
            "originalFilename" to originalFilename,
            "encoding" to "binary",
        )
    }
}
