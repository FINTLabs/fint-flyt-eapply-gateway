package no.novari.flyt.eapply.gateway.instance

import no.novari.fint.model.resource.Link
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import org.apache.kafka.common.TopicPartition
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.springframework.kafka.listener.ConsumerSeekAware
import tools.jackson.module.kotlin.jacksonObjectMapper

class ResourceEntityConfigurationTest {
    private val cache = ResourceEntityConfiguration().arkivressursResourceCache()
    private val listeners = ResourceEntityConsumers(mock(), cache, mock(), mock(), mock())

    @Test
    fun `uses the Kafka key for updates and tombstones`() {
        val mapper = jacksonObjectMapper()
        val resource =
            mapper.readValue(
                mapper.writeValueAsString(
                    ArkivressursResource().apply { addSelf(Link("https://example.org/arkivressurs/42")) },
                ),
                ArkivressursResource::class.java,
            )
        val updatedResource = ArkivressursResource().apply { addSelf(Link("https://example.org/arkivressurs/43")) }

        listeners.onArkivressursResource(resource, "resource-key")
        assertThat(cache.get("resource-key")).isSameAs(resource)

        listeners.onArkivressursResource(updatedResource, "resource-key")
        assertThat(cache.get("resource-key")).isSameAs(updatedResource)

        listeners.onArkivressursResource(null, "resource-key")
        assertThat(cache.getOrNull("resource-key")).isNull()
    }

    @Test
    fun `ignores a record without a Kafka key`() {
        listeners.onArkivressursResource(ArkivressursResource(), null)
        listeners.onArkivressursResource(null, null)

        assertThat(cache.values()).isEmpty()
    }

    @Test
    fun `assignment rebuilds the caches from the beginning`() {
        val callback = mock<ConsumerSeekAware.ConsumerSeekCallback>()
        val assignments = mapOf(TopicPartition("fintlabs-no.flyt.entity.arkiv-noark-arkivressurs", 0) to 42L)

        listeners.onPartitionsAssigned(assignments, callback)

        verify(callback).seekToBeginning(assignments.keys)
    }
}
