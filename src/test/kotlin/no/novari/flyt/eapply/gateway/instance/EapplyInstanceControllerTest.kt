package no.novari.flyt.eapply.gateway.instance

import no.novari.flyt.eapply.gateway.instance.model.EapplyInstance
import no.novari.flyt.eapply.gateway.instance.model.EapplyInstanceElement
import no.novari.flyt.eapply.gateway.instance.model.EapplyInstanceMetadata
import no.novari.flyt.gateway.instance.MultipartInstanceProcessor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.mock.web.MockMultipartHttpServletRequest
import org.springframework.web.multipart.MultipartFile

class EapplyInstanceControllerTest {
    private val eapplyInstanceProcessor: MultipartInstanceProcessor<EapplyInstance> = mock()
    private val eapplyCaseStatusService: EapplyCaseStatusService = mock()
    private val controller =
        EapplyInstanceController(
            eapplyInstanceProcessor = eapplyInstanceProcessor,
            eapplyCaseStatusService = eapplyCaseStatusService,
        )

    @Test
    fun `passes request part instance and excludes it from multipart files`() {
        val instance =
            EapplyInstance(
                metadata =
                    EapplyInstanceMetadata(
                        formId = "eapply-journalpost",
                        instanceId = "instance-123",
                    ),
                elements =
                    listOf(
                        EapplyInstanceElement(
                            id = "Journalpost.Title",
                        ),
                    ),
            )
        val request =
            MockMultipartHttpServletRequest().apply {
                addFile(
                    MockMultipartFile(
                        "instance",
                        "instance.json",
                        MediaType.APPLICATION_OCTET_STREAM_VALUE,
                        """
                        {
                          "metadata": {
                            "formId": "eapply-journalpost",
                            "instanceId": "instance-123"
                          },
                          "elements": [
                            {
                              "id": "Journalpost.Title",
                              "value": "Soknad"
                            }
                          ]
                        }
                        """.trimIndent().toByteArray(),
                    ),
                )
                addFile(
                    MockMultipartFile(
                        "mainDocument",
                        "soknad.pdf",
                        MediaType.APPLICATION_PDF_VALUE,
                        "pdf-content".toByteArray(),
                    ),
                )
            }

        controller.postMultipartInstance(instance, request)

        val processedInstance = argumentCaptor<EapplyInstance>()
        val processedMultipartFiles = argumentCaptor<Collection<MultipartFile>>()
        verify(eapplyInstanceProcessor).processInstance(processedInstance.capture(), processedMultipartFiles.capture())
        assertEquals("eapply-journalpost", processedInstance.firstValue.metadata?.formId)
        assertEquals("instance-123", processedInstance.firstValue.metadata?.instanceId)
        assertEquals(listOf("mainDocument"), processedMultipartFiles.firstValue.map { it.name })
    }
}
