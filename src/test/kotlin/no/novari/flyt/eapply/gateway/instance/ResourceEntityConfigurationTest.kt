package no.novari.flyt.eapply.gateway.instance

import no.novari.cache.FintCache
import no.novari.fint.model.resource.Link
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions

class ResourceEntityConfigurationTest {
    private val cache: FintCache<String, ArkivressursResource> = mock()

    @Test
    fun `uses the Kafka key for updates and tombstones`() {
        val resource = ArkivressursResource().apply { addSelf(Link("https://example.org/arkivressurs/42")) }
        val updatedResource = ArkivressursResource().apply { addSelf(Link("https://example.org/arkivressurs/43")) }
        val tombstone = ConsumerRecord<String, ArkivressursResource>("arkivressurs", 0, 2, "resource-key", null)

        cache.applyResourceRecord(ConsumerRecord("arkivressurs", 0, 0, "resource-key", resource))
        cache.applyResourceRecord(ConsumerRecord("arkivressurs", 0, 1, "resource-key", updatedResource))
        cache.applyResourceRecord(tombstone)

        inOrder(cache).apply {
            verify(cache).put("resource-key", resource)
            verify(cache).put("resource-key", updatedResource)
            verify(cache).remove("resource-key")
            verifyNoMoreInteractions()
        }
    }

    @Test
    fun `ignores a record without a Kafka key`() {
        val record = ConsumerRecord<String, ArkivressursResource>("arkivressurs", 0, 0, null, null)

        cache.applyResourceRecord(record)

        verifyNoInteractions(cache)
    }
}
