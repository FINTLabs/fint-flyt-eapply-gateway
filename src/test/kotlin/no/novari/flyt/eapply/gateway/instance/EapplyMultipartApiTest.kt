package no.novari.flyt.eapply.gateway.instance

import no.novari.flyt.gateway.instance.FileClient
import no.novari.flyt.gateway.instance.InstanceProcessorFactoryService
import no.novari.flyt.gateway.instance.IntgrConfClient
import no.novari.flyt.gateway.instance.error.GlobalExceptionHandler
import no.novari.flyt.gateway.instance.kafka.InstanceErrorEventProducerService
import no.novari.flyt.gateway.instance.kafka.ReceivedInstanceEventProducerService
import no.novari.flyt.gateway.instance.model.Integration
import no.novari.flyt.gateway.instance.validation.InstanceValidationService
import no.novari.flyt.security.FlytSecurityProperties
import no.novari.flyt.security.SourceApplication
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean
import tools.jackson.module.kotlin.jsonMapper
import tools.jackson.module.kotlin.kotlinModule

/** The starter's processor and the eApply mapper behind the controller. */
class EapplyMultipartApiTest {
    private val validator = LocalValidatorFactoryBean().apply { afterPropertiesSet() }
    private val fileClient = mock<FileClient>()
    private val instanceErrorEventProducerService = mock<InstanceErrorEventProducerService>()
    private val intgrConfClient =
        mock<IntgrConfClient> {
            on { getIntegration(any()) } doReturn
                Integration(
                    id = 1L,
                    sourceApplicationId = SourceApplication.EAPPLY.id,
                    sourceApplicationIntegrationId = "eapply-journalpost",
                    destination = "arkiv",
                    state = Integration.State.ACTIVE,
                    activeConfigurationId = 2L,
                )
        }
    private val processor =
        EapplyInstanceProcessorConfiguration().eapplyInstanceProcessor(
            InstanceProcessorFactoryService(
                intgrConfClient,
                InstanceValidationService(validator),
                mock<ReceivedInstanceEventProducerService>(),
                instanceErrorEventProducerService,
                FlytSecurityProperties(
                    external =
                        FlytSecurityProperties.External(
                            paths = listOf("/api/eapply/instances/**"),
                            sourceApplication = SourceApplication.EAPPLY,
                        ),
                ),
                fileClient,
            ),
            EapplyInstanceMapper(mock()),
        )
    private val mvc =
        standaloneSetup(EapplyInstanceController(processor, mock()))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(JacksonJsonHttpMessageConverter(jsonMapper { addModule(kotlinModule()) }))
            .setValidator(validator)
            .build()

    @AfterEach
    fun closeValidator() = validator.close()

    @Test
    fun `a wildcard media type for a file part is rejected with 422 before the upload`() {
        val instance =
            """
            {"metadata":{"formId":"eapply-journalpost","instanceId":"instance-1"},
             "elements":[{"id":"MainDocument","value":{"fileName":"soknad.pdf","mediaType":"application/*",
                          "partName":"mainDocument"}}]}
            """.trimIndent()

        mvc
            .perform(
                multipart("/api/eapply/instances")
                    .file(MockMultipartFile("instance", "", MediaType.APPLICATION_JSON_VALUE, instance.toByteArray()))
                    .file(MockMultipartFile("mainDocument", "soknad.pdf", "application/pdf", "pdf".toByteArray())),
            ).andExpect(status().isUnprocessableContent)
            .andExpect(jsonPath("$.message").value(startsWith("Invalid media type 'application/*'")))

        verifyNoInteractions(fileClient)
        verify(instanceErrorEventProducerService).publishInstanceRejectedErrorEvent(any(), any())
    }
}
