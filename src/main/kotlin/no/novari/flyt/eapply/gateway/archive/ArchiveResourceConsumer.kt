package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.errors.TimeoutException
import org.apache.kafka.common.errors.TopicAuthorizationException
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.event.ListenerContainerIdleEvent
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.listener.ConsumerSeekAware
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.kafka.support.converter.ConversionException
import org.springframework.kafka.support.converter.RecordMessageConverter
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

private const val ARCHIVE_RESOURCE_LISTENER_ID = "archive-resources"
private val TOPIC_METADATA_TIMEOUT = Duration.ofSeconds(2)
private val TOPIC_METADATA_RETRY_DELAY = Duration.ofSeconds(15)

@Component
class ArchiveResourceConsumer(
    administrativEnhetResourceCache: ArchiveResourceCache<AdministrativEnhetResource>,
    tilgangsrestriksjonResourceCache: ArchiveResourceCache<TilgangsrestriksjonResource>,
    skjermingshjemmelResourceCache: ArchiveResourceCache<SkjermingshjemmelResource>,
    private val messageConverter: RecordMessageConverter,
) : ConsumerSeekAware {
    private val log = LoggerFactory.getLogger(javaClass)
    private val cachesByTopic =
        listOf(administrativEnhetResourceCache, tilgangsrestriksjonResourceCache, skjermingshjemmelResourceCache)
            .associateBy { it.topic }

    // Only accessed on the consumer thread, including the synchronous idle event.
    private val assignedPartitions = mutableSetOf<TopicPartition>()
    private var replayEndOffsets: Map<TopicPartition, Long>? = null
    private var nextTopicMetadataCheck = Instant.MIN

    // Each pod needs the complete resource lists, including while two pods are running during a rollout.
    @KafkaListener(
        id = ARCHIVE_RESOURCE_LISTENER_ID,
        groupId = "\${spring.kafka.consumer.group-id}-archive-\${HOSTNAME:\${random.uuid}}",
        topics = [
            "#{@administrativEnhetResourceTopic.name}",
            "#{@tilgangsrestriksjonResourceTopic.name}",
            "#{@skjermingshjemmelResourceTopic.name}",
        ],
        concurrency = "1",
        batch = "true",
        ackMode = "MANUAL",
        properties = ["enable.auto.commit=false", "allow.auto.create.topics=false"],
        containerPostProcessor = "archiveResourceContainerPostProcessor",
    )
    fun consume(
        records: ConsumerRecords<String, Any>,
        consumer: Consumer<*, *>,
    ) {
        records.forEach { record ->
            try {
                cachesByTopic.getValue(record.topic()).update(record, messageConverter)
            } catch (e: ConversionException) {
                throw BatchListenerFailedException("Could not read archive resource", e, record)
            }
        }
        // The Kafka position includes the whole poll, so check it after applying the entire batch.
        checkReplayProgress(consumer)
    }

    override fun onPartitionsAssigned(
        assignments: Map<TopicPartition, Long>,
        callback: ConsumerSeekAware.ConsumerSeekCallback,
    ) {
        resetReplay()
        assignedPartitions.addAll(assignments.keys)
        callback.seekToBeginning(assignedPartitions)
    }

    override fun onPartitionsRevoked(partitions: Collection<TopicPartition>?) {
        if (partitions == null) assignedPartitions.clear() else assignedPartitions.removeAll(partitions)
        resetReplay()
    }

    @EventListener
    fun onIdle(event: ListenerContainerIdleEvent) {
        if (event.getContainer(MessageListenerContainer::class.java).listenerId == ARCHIVE_RESOURCE_LISTENER_ID) {
            // Empty partitions and gaps at the end of compacted topics may never produce a record.
            event.consumer?.let(::checkReplayProgress)
        }
    }

    private fun checkReplayProgress(consumer: Consumer<*, *>) {
        val loading = cachesByTopic.values.filter { it.replayState == ArchiveResourceReplayState.LOADING }
        if (loading.isEmpty()) return

        val assignedTopics = assignedPartitions.mapTo(mutableSetOf()) { it.topic() }
        val unassigned = loading.filter { it.topic !in assignedTopics }
        if (unassigned.isNotEmpty()) checkTopicMetadata(consumer, unassigned)
        if (assignedPartitions.isEmpty()) return

        val endOffsets = replayEndOffsets ?: consumer.endOffsets(assignedPartitions).also { replayEndOffsets = it }
        loading.forEach { cache ->
            val topicOffsets = endOffsets.filterKeys { it.topic() == cache.topic }
            if (topicOffsets.isNotEmpty() &&
                topicOffsets.all { (partition, end) -> consumer.position(partition) >= end }
            ) {
                cache.completeReplay()
            }
        }
    }

    private fun checkTopicMetadata(
        consumer: Consumer<*, *>,
        unassigned: List<ArchiveResourceCache<*>>,
    ) {
        val now = Instant.now()
        if (now.isBefore(nextTopicMetadataCheck)) return
        nextTopicMetadataCheck = now.plus(TOPIC_METADATA_RETRY_DELAY)

        unassigned.forEach { cache ->
            try {
                if (consumer.partitionsFor(cache.topic, TOPIC_METADATA_TIMEOUT).isNullOrEmpty()) {
                    cache.markTopicUnavailable()
                    log.warn("No partitions found for archive resource topic {}", cache.topic)
                }
            } catch (_: TopicAuthorizationException) {
                cache.markTopicUnavailable()
                log.warn("Kafka denied access to archive resource topic {}", cache.topic)
            } catch (_: TimeoutException) {
                log.debug("Timed out checking archive resource topic {}", cache.topic)
            }
        }
    }

    private fun resetReplay() {
        replayEndOffsets = null
        nextTopicMetadataCheck = Instant.MIN
        cachesByTopic.values.forEach { it.reset() }
    }
}
