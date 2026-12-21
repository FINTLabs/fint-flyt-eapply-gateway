package no.novari.flyt.eapply.gateway.archive

import com.github.benmanes.caffeine.cache.Caffeine
import no.novari.fint.model.resource.FintResource
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.support.converter.RecordMessageConverter
import java.time.Duration
import java.time.Instant

// Allow 12 hours beyond the expected daily full publication.
private val ARCHIVE_RESOURCE_MAX_AGE: Duration = Duration.ofHours(36)

internal enum class ArchiveResourceReplayState(
    val unavailableReason: String? = null,
) {
    LOADING("Archive options are still loading."),
    TOPIC_UNAVAILABLE("The Kafka topic for this archive option list is unavailable."),
    COMPLETE,
}

internal class ArchiveResourcesUnavailableException(
    message: String,
) : RuntimeException(message)

class ArchiveResourceCache<T : FintResource>(
    val topic: String,
    private val resourceType: Class<T>,
) {
    // Retain the latest record for each key, including stale records, to distinguish expiry from a true empty list.
    private val records = Caffeine.newBuilder().maximumSize(1_000_000).build<String, PublishedResource<T>>()

    @Volatile
    internal var replayState = ArchiveResourceReplayState.LOADING
        private set

    @Synchronized
    internal fun update(
        record: ConsumerRecord<String, Any>,
        messageConverter: RecordMessageConverter,
    ) {
        val key = record.key() ?: return
        if (record.value() == null) {
            records.invalidate(key)
            return
        }

        val resource = resourceType.cast(messageConverter.toMessage(record, null, null, resourceType).payload)
        records.put(key, PublishedResource(resource, Instant.ofEpochMilli(record.timestamp())))
    }

    @Synchronized
    internal fun reset() {
        replayState = ArchiveResourceReplayState.LOADING
        records.invalidateAll()
    }

    @Synchronized
    internal fun completeReplay() {
        replayState = ArchiveResourceReplayState.COMPLETE
    }

    @Synchronized
    internal fun markTopicUnavailable() {
        replayState = ArchiveResourceReplayState.TOPIC_UNAVAILABLE
    }

    @Synchronized
    internal fun currentValues(now: Instant = Instant.now()): List<T> {
        replayState.unavailableReason?.let { throw ArchiveResourcesUnavailableException(it) }

        // Use the Kafka timestamp so that replay cannot give a removed record a new lifetime.
        val cutoff = now.minus(ARCHIVE_RESOURCE_MAX_AGE)
        val snapshot = records.asMap().values
        val values =
            snapshot
                .asSequence()
                .filter { !it.publishedAt.isBefore(cutoff) }
                .map { it.resource }
                .distinct()
                .toList()
        if (values.isEmpty() && snapshot.isNotEmpty()) {
            throw ArchiveResourcesUnavailableException("All Kafka data for this archive option list has expired.")
        }
        return values
    }

    private data class PublishedResource<T>(
        val resource: T,
        val publishedAt: Instant,
    )
}
