package no.novari.flyt.eapply

import no.novari.fint.model.felles.kompleksedatatyper.Periode
import no.novari.fint.model.resource.Link
import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import no.novari.flyt.eapply.gateway.instance.EapplyCaseStatusService
import no.novari.flyt.eapply.gateway.instance.ResourceEntityConsumers
import no.novari.flyt.eapply.gateway.instance.model.CaseStatus
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Date

/**
 * Starts the app with its own security configuration, behind the context path the overlays set.
 * Archive options are read from the real caches, populated through the resource listeners.
 */
@SpringBootTest(
    properties = [
        "fint.org-id=fintlabs.no",
        "novari.kafka.topic.org-id=fintlabs-no",
        "spring.kafka.admin.auto-create=false",
        "spring.kafka.listener.auto-startup=false",
        "fint.flyt.authorization.sso.client-id=internal-client",
        "fint.flyt.authorization.sso.client-secret=test",
        "fint.sso.client-id=file-client",
        "fint.sso.client-secret=test",
        "fint.flyt.eapply.sso.client-id=$EAPPLY_CLIENT",
        "server.servlet.context-path=$CONTEXT_PATH",
    ],
)
@AutoConfigureMockMvc
class SourceApplicationAccessTest {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var resourceConsumers: ResourceEntityConsumers

    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    @MockitoBean
    private lateinit var caseStatusService: EapplyCaseStatusService

    @ParameterizedTest
    @CsvSource("$EAPPLY_CLIENT, 200", "internal-client, 401", "another-client, 401")
    fun `only the eApply client reaches the eApply routes`(
        client: String,
        expectedStatus: Int,
    ) {
        whenever(caseStatusService.getCaseStatus("instance-1")).thenReturn(CaseStatus("2026/1"))
        mockToken(client)

        getWithToken("/api/eapply/instances/instance-1/status").andExpect(status().`is`(expectedStatus))
        archiveOptionPaths.forEach { path -> getWithToken(path).andExpect(status().`is`(expectedStatus)) }
    }

    @Test
    fun `archive options reflect valid Kafka resources updates and tombstones`() {
        mockToken(EAPPLY_CLIENT)
        archiveOptionPaths.forEach { path ->
            getWithToken(path).andExpect(status().isOk).andExpect(content().json("[]"))
        }

        val administrativEnhet =
            AdministrativEnhetResource().apply {
                navn = "Tannlegevakt"
                addSelf(Link("$FINT_ARKIV/noark/administrativenhet/another-id/123"))
                addSelf(Link(ADMINISTRATIV_ENHET_LINK))
            }
        val tilgangsrestriksjon =
            TilgangsrestriksjonResource().apply {
                kode = "SPO"
                navn = "Sensitivt persondokument"
                addSelf(Link(TILGANGSRESTRIKSJON_LINK))
            }
        val skjermingshjemmel =
            SkjermingshjemmelResource().apply {
                kode = HJEMMELSKODE
                navn = "$HJEMMELSKODE (opplysninger for å unngå straffbare handlinger)"
                addSelf(Link("$SKJERMINGSHJEMMEL_PREFIX/200002"))
            }

        val expiredUnit =
            AdministrativEnhetResource().apply {
                navn = "Expired unit"
                gyldighetsperiode = Periode().apply { slutt = Date.from(Instant.now().minus(2, ChronoUnit.DAYS)) }
                addSelf(Link("$FINT_ARKIV/noark/administrativenhet/systemid/123"))
            }
        val futureRestriction =
            TilgangsrestriksjonResource().apply {
                kode = "Future"
                navn = "Future access restriction"
                gyldighetsperiode = Periode().apply { start = Date.from(Instant.now().plus(2, ChronoUnit.DAYS)) }
                addSelf(Link("$FINT_ARKIV/kodeverk/tilgangsrestriksjon/systemid/200005"))
            }
        val inactiveGround =
            SkjermingshjemmelResource().apply {
                kode = "Inactive"
                navn = "Inactive legal ground"
                passiv = true
                addSelf(Link("$SKJERMINGSHJEMMEL_PREFIX/200003"))
            }

        try {
            resourceConsumers.onAdministrativEnhetResource(administrativEnhet, "admin-key")
            resourceConsumers.onAdministrativEnhetResource(expiredUnit, "expired-admin-key")
            resourceConsumers.onTilgangsrestriksjonResource(tilgangsrestriksjon, "access-key")
            resourceConsumers.onTilgangsrestriksjonResource(futureRestriction, "future-access-key")
            resourceConsumers.onSkjermingshjemmelResource(skjermingshjemmel, "shielding-key")
            resourceConsumers.onSkjermingshjemmelResource(inactiveGround, "inactive-shielding-key")

            getWithToken(ADMINISTRATIV_ENHET_PATH)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").isString)
                .andExpect(jsonPath("$[0].id").value("200193"))
                .andExpect(jsonPath("$[0].displayName").value("Tannlegevakt #200193"))
            getWithToken(TILGANGSRESTRIKSJON_PATH)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").isString)
                .andExpect(jsonPath("$[0].id").value("200004"))
                .andExpect(jsonPath("$[0].displayName").value("[SPO] Sensitivt persondokument #200004"))
            getWithToken(SKJERMINGSHJEMMEL_PATH)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].technicalId").isString)
                .andExpect(jsonPath("$[0].technicalId").value("200002"))
                .andExpect(jsonPath("$[0].functionalId").value(HJEMMELSKODE))
                .andExpect(jsonPath("$[0].displayName").value("[$HJEMMELSKODE] ${skjermingshjemmel.navn} #200002"))

            val updatedUnit =
                AdministrativEnhetResource().apply {
                    navn = "Tannlegevakt Vest"
                    addSelf(Link(ADMINISTRATIV_ENHET_LINK))
                }
            resourceConsumers.onAdministrativEnhetResource(updatedUnit, "admin-key")
            getWithToken(ADMINISTRATIV_ENHET_PATH)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].displayName").value("Tannlegevakt Vest #200193"))

            resourceConsumers.onAdministrativEnhetResource(null, "admin-key")
            getWithToken(ADMINISTRATIV_ENHET_PATH).andExpect(content().json("[]"))
        } finally {
            resourceConsumers.onAdministrativEnhetResource(null, "admin-key")
            resourceConsumers.onAdministrativEnhetResource(null, "expired-admin-key")
            resourceConsumers.onTilgangsrestriksjonResource(null, "access-key")
            resourceConsumers.onTilgangsrestriksjonResource(null, "future-access-key")
            resourceConsumers.onSkjermingshjemmelResource(null, "shielding-key")
            resourceConsumers.onSkjermingshjemmelResource(null, "inactive-shielding-key")
        }

        archiveOptionPaths.forEach { path ->
            getWithToken(path).andExpect(status().isOk).andExpect(content().json("[]"))
        }
    }

    @Test
    fun `archive options require a bearer token`() {
        archiveOptionPaths.forEach { path ->
            mvc.perform(get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH)).andExpect(status().isUnauthorized)
        }
    }

    private fun getWithToken(path: String): ResultActions =
        mvc.perform(get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH).header("Authorization", "Bearer token"))

    private fun mockToken(client: String) {
        // NAM sets aud to the client that asked for a client_credentials token.
        whenever(jwtDecoder.decode(any())).thenReturn(
            Jwt
                .withTokenValue("token")
                .header("alg", "none")
                .subject(client)
                .audience(listOf(client))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build(),
        )
    }
}

private const val EAPPLY_CLIENT = "eapply-client"
private const val CONTEXT_PATH = "/fintlabs-no"
private const val ADMINISTRATIV_ENHET_PATH = "/api/eapply/noark/administrativenhet"
private const val TILGANGSRESTRIKSJON_PATH = "/api/eapply/kodeverk/tilgangsrestriksjon"
private const val SKJERMINGSHJEMMEL_PATH = "/api/eapply/kodeverk/skjermingshjemmel"
private const val FINT_ARKIV = "https://api.felleskomponent.no/arkiv"
private const val ADMINISTRATIV_ENHET_LINK = "$FINT_ARKIV/noark/administrativenhet/systemid/200193"
private const val TILGANGSRESTRIKSJON_LINK = "$FINT_ARKIV/kodeverk/tilgangsrestriksjon/systemid/200004"
private const val SKJERMINGSHJEMMEL_PREFIX = "$FINT_ARKIV/kodeverk/skjermingshjemmel/systemid"
private const val HJEMMELSKODE = "Offl. § 24 tredje ledd"
private val archiveOptionPaths = listOf(ADMINISTRATIV_ENHET_PATH, TILGANGSRESTRIKSJON_PATH, SKJERMINGSHJEMMEL_PATH)
