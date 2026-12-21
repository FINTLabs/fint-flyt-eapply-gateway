package no.novari.flyt.eapply

import no.novari.fint.model.felles.kompleksedatatyper.Periode
import no.novari.fint.model.resource.FintResource
import no.novari.fint.model.resource.Link
import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import no.novari.flyt.eapply.gateway.instance.EapplyCaseStatusService
import no.novari.flyt.eapply.gateway.instance.model.CaseStatus
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.record.TimestampType
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.mock.MockConsumerFactory
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Optional

/**
 * Starts the app with its own security configuration, behind the context path the overlays set.
 * The gateway checks the eApply client on decoded tokens and consumes archive records through a mock Kafka consumer.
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
@Import(ArchiveKafkaTestConfiguration::class)
class SourceApplicationAccessTest {
    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var kafkaListeners: KafkaListenerEndpointRegistry

    @Autowired
    private lateinit var archiveKafkaConsumer: MockConsumer<Any, Any>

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
        val archiveStatus = if (expectedStatus == 200) 503 else expectedStatus
        archiveOptionPaths.forEach { path -> getWithToken(path).andExpect(status().`is`(archiveStatus)) }
    }

    @Test
    fun `archive options wait for replay and reflect valid fresh Kafka records`() {
        mockToken(EAPPLY_CLIENT)
        getHealth("/actuator/health").andExpect(status().isOk)
        getHealth("/actuator/health/liveness").andExpect(status().isOk)
        getHealth("/actuator/health/readiness").andExpect(status().isServiceUnavailable)
        archiveOptionPaths.forEach { path ->
            getWithToken(path).andExpect(status().isServiceUnavailable)
        }

        val archiveListener = requireNotNull(kafkaListeners.getListenerContainer("archive-resources"))
        val administrativEnhetPartition = TopicPartition("fintlabs-no.flyt.entity.arkiv-noark-administrativenhet", 0)
        val compactedPartition = TopicPartition(administrativEnhetPartition.topic(), 1)
        val tilgangsrestriksjonPartition =
            TopicPartition("fintlabs-no.flyt.entity.arkiv-kodeverk-tilgangsrestriksjon", 0)
        val skjermingshjemmelPartition = TopicPartition("fintlabs-no.flyt.entity.arkiv-kodeverk-skjermingshjemmel", 0)
        val endOffsets =
            mapOf(
                administrativEnhetPartition to 3L,
                compactedPartition to 2L,
                tilgangsrestriksjonPartition to 0L,
                skjermingshjemmelPartition to 2L,
            )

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
        val futureRestriction =
            TilgangsrestriksjonResource().apply {
                kode = "Future"
                navn = "Future access restriction"
                gyldighetsperiode = Periode().apply { start = Date.from(Instant.now().plus(2, ChronoUnit.DAYS)) }
                addSelf(Link("$FINT_ARKIV/kodeverk/tilgangsrestriksjon/systemid/200005"))
            }
        val skjermingshjemmel =
            SkjermingshjemmelResource().apply {
                kode = HJEMMELSKODE
                navn = "$HJEMMELSKODE (opplysninger for å unngå straffbare handlinger)"
                addSelf(Link("$SKJERMINGSHJEMMEL_PREFIX/200002"))
            }
        val inactiveGround =
            SkjermingshjemmelResource().apply {
                kode = "Inactive"
                navn = "Inactive legal ground"
                passiv = true
                addSelf(Link("$SKJERMINGSHJEMMEL_PREFIX/200003"))
            }
        val expiredUnit =
            AdministrativEnhetResource().apply {
                navn = "Expired unit"
                gyldighetsperiode = Periode().apply { slutt = Date.from(Instant.now().minus(2, ChronoUnit.DAYS)) }
                addSelf(Link("$FINT_ARKIV/noark/administrativenhet/systemid/123"))
            }
        val staleUnit =
            AdministrativEnhetResource().apply {
                navn = "Removed from the last publication"
                addSelf(Link("$FINT_ARKIV/noark/administrativenhet/systemid/124"))
            }

        archiveKafkaConsumer.schedulePollTask {
            archiveKafkaConsumer.updateBeginningOffsets(endOffsets.mapValues { 0L })
            archiveKafkaConsumer.updateEndOffsets(endOffsets)
            archiveKafkaConsumer.rebalance(endOffsets.keys)
            archiveKafkaConsumer.addRecord(archiveRecord(administrativEnhetPartition, 0, "admin", administrativEnhet))
            archiveKafkaConsumer.addRecord(archiveRecord(administrativEnhetPartition, 1, "expired", expiredUnit))
            archiveKafkaConsumer.addRecord(
                archiveRecord(
                    administrativEnhetPartition,
                    2,
                    "stale",
                    staleUnit,
                    Instant.now().minus(37, ChronoUnit.HOURS),
                ),
            )
            archiveKafkaConsumer.addRecord(archiveRecord(skjermingshjemmelPartition, 0, "ground", skjermingshjemmel))
            archiveKafkaConsumer.addRecord(archiveRecord(skjermingshjemmelPartition, 1, "inactive", inactiveGround))
        }

        archiveListener.start()
        try {
            await().untilAsserted {
                getWithToken(TILGANGSRESTRIKSJON_PATH).andExpect(status().isOk).andExpect(content().json("[]"))
                getWithToken(SKJERMINGSHJEMMEL_PATH)
                    .andExpect(status().isOk)
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].technicalId").isString)
                    .andExpect(jsonPath("$[0].technicalId").value("200002"))
                    .andExpect(jsonPath("$[0].functionalId").value(HJEMMELSKODE))
                    .andExpect(jsonPath("$[0].displayName").value("[$HJEMMELSKODE] ${skjermingshjemmel.navn} #200002"))
                getWithToken(ADMINISTRATIV_ENHET_PATH).andExpect(status().isServiceUnavailable)
                getHealth("/actuator/health/readiness").andExpect(status().isServiceUnavailable)
            }

            archiveKafkaConsumer.schedulePollTask {
                // Kafka advances past compacted offsets without delivering a record from the partition.
                archiveKafkaConsumer.seek(compactedPartition, 2L)
                archiveKafkaConsumer.addRecord(
                    archiveRecord(tilgangsrestriksjonPartition, 0, "access", tilgangsrestriksjon),
                )
                archiveKafkaConsumer.addRecord(
                    archiveRecord(tilgangsrestriksjonPartition, 1, "future", futureRestriction),
                )
            }
            await().untilAsserted {
                getHealth("/actuator/health/readiness").andExpect(status().isOk)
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
            }

            archiveKafkaConsumer.schedulePollTask {
                archiveKafkaConsumer.addRecord(archiveRecord(administrativEnhetPartition, 3, "admin", null))
            }
            await().untilAsserted {
                getWithToken(ADMINISTRATIV_ENHET_PATH).andExpect(status().isOk).andExpect(content().json("[]"))
            }
        } finally {
            archiveListener.stop()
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

    private fun getHealth(path: String): ResultActions = mvc.perform(get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH))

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

@TestConfiguration(proxyBeanMethods = false)
class ArchiveKafkaTestConfiguration {
    @Bean
    fun archiveKafkaConsumer(): MockConsumer<Any, Any> = MockConsumer("earliest")

    @Bean
    fun kafkaConsumerFactory(archiveKafkaConsumer: MockConsumer<Any, Any>): MockConsumerFactory<Any, Any> =
        object : MockConsumerFactory<Any, Any>({ archiveKafkaConsumer }) {
            override fun getConfigurationProperties(): Map<String, Any> =
                mapOf(ConsumerConfig.GROUP_ID_CONFIG to "fint-flyt-eapply-gateway")
        }
}

private fun archiveRecord(
    partition: TopicPartition,
    offset: Long,
    key: String,
    resource: FintResource?,
    publishedAt: Instant = Instant.now(),
): ConsumerRecord<Any, Any> =
    ConsumerRecord(
        partition.topic(),
        partition.partition(),
        offset,
        publishedAt.toEpochMilli(),
        TimestampType.CREATE_TIME,
        0,
        0,
        key,
        resource?.let(JsonMapper.shared()::writeValueAsString),
        RecordHeaders(),
        Optional.empty(),
    )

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
