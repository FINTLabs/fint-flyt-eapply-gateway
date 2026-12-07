package no.novari.flyt.eapply

import no.novari.flyt.eapply.gateway.instance.model.EapplyInstance
import no.novari.flyt.gateway.instance.MultipartInstanceProcessor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.web.multipart.MultipartFile
import java.time.Instant

/** The `instance` part must be sent as `application/json`; other content types are rejected before processing. */
@SpringBootTest(
    properties = [
        "fint.org-id=fintlabs.no",
        "novari.kafka.topic.org-id=fintlabs-no",
        "spring.kafka.admin.auto-create=false",
        "fint.flyt.authorization.sso.client-id=internal-client",
        "fint.flyt.authorization.sso.client-secret=test",
        "fint.sso.client-id=file-client",
        "fint.sso.client-secret=test",
        "fint.flyt.eapply.sso.client-id=$EAPPLY_CLIENT",
    ],
)
@AutoConfigureMockMvc
class MultipartInstancePartTest {
    @Autowired
    private lateinit var mvc: MockMvc

    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    @MockitoBean
    private lateinit var eapplyInstanceProcessor: MultipartInstanceProcessor<EapplyInstance>

    @ParameterizedTest
    @CsvSource("application/json, 202", "text/plain, 415", "application/octet-stream, 415")
    fun `reads the instance part only as JSON`(
        contentType: String,
        expectedStatus: Int,
    ) {
        whenever(jwtDecoder.decode(any())).thenReturn(
            Jwt
                .withTokenValue("token")
                .header("alg", "none")
                .subject(EAPPLY_CLIENT)
                .audience(listOf(EAPPLY_CLIENT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build(),
        )
        whenever(eapplyInstanceProcessor.processInstance(any<EapplyInstance>(), any())).thenReturn(
            ResponseEntity.accepted().build(),
        )
        val instance =
            """{"metadata":{"formId":"eapply-journalpost","instanceId":"instance-1"},"elements":[{"id":"Title","value":"x"}]}"""

        val status =
            mvc
                .perform(
                    multipart("/api/eapply/instances")
                        .file(MockMultipartFile("instance", "", contentType, instance.toByteArray()))
                        .file(MockMultipartFile("mainDocument", "soknad.pdf", "application/pdf", "pdf".toByteArray()))
                        .header("Authorization", "Bearer token"),
                ).andReturn()
                .response.status

        assertThat(status).isEqualTo(expectedStatus)
        if (expectedStatus != 202) {
            verifyNoInteractions(eapplyInstanceProcessor)
            return
        }
        val processedInstance = argumentCaptor<EapplyInstance>()
        val files = argumentCaptor<Collection<MultipartFile>>()
        verify(eapplyInstanceProcessor).processInstance(processedInstance.capture(), files.capture())
        assertThat(processedInstance.firstValue.metadata?.instanceId).isEqualTo("instance-1")
        assertThat(files.firstValue.map { it.name }).containsExactly("mainDocument")
    }
}

private const val EAPPLY_CLIENT = "eapply-client"
