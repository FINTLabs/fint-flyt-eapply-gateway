package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.FintResource
import no.novari.flyt.cache.FlytCache
import no.novari.flyt.eapply.gateway.instance.update
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.support.converter.RecordMessageConverter
import java.time.Duration
import java.time.Instant

// The daily republish can run up to 12 hours late before its previous snapshot expires.
private val ARCHIVE_RESOURCE_MAX_AGE: Duration = Duration.ofHours(36)

class ArchiveResourceCache<T : FintResource>(
    val topic: String,
    private val resourceType: Class<T>,
) {
    private val records = FlytCache<String, PublishedResource<T>>(topic, ARCHIVE_RESOURCE_MAX_AGE)

    @Volatile
    var isReady = false
        private set

    internal fun update(
        record: ConsumerRecord<String, Any>,
        messageConverter: RecordMessageConverter,
    ) {
        val key = record.key() ?: return
        val resource =
            record.value()?.let {
                resourceType.cast(messageConverter.toMessage(record, null, null, resourceType).payload)
            }
        records.update(key, resource?.let { PublishedResource(it, Instant.ofEpochMilli(record.timestamp())) })
    }

    @Synchronized
    internal fun reset() {
        isReady = false
        records.clear()
    }

    @Synchronized
    internal fun completeReplay() {
        isReady = true
    }

    @Synchronized
    internal fun currentValues(now: Instant = Instant.now()): List<T>? {
        if (!isReady) return null

        // Use the Kafka timestamp so that replay cannot give a removed record a new lifetime.
        val cutoff = now.minus(ARCHIVE_RESOURCE_MAX_AGE)
        return records
            .values()
            .asSequence()
            .filter { !it.publishedAt.isBefore(cutoff) }
            .map { it.resource }
            .distinct()
            .toList()
    }

    private data class PublishedResource<T>(
        val resource: T,
        val publishedAt: Instant,
    )
}
