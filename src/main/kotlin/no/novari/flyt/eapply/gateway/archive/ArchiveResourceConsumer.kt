package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.common.TopicPartition
import org.springframework.context.event.EventListener
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.event.ListenerContainerIdleEvent
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.listener.ConsumerSeekAware
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.kafka.support.converter.ConversionException
import org.springframework.kafka.support.converter.RecordMessageConverter
import org.springframework.stereotype.Component

private const val ARCHIVE_RESOURCE_LISTENER_ID = "archive-resources"

@Component
class ArchiveResourceConsumer(
    administrativEnhetResourceCache: ArchiveResourceCache<AdministrativEnhetResource>,
    tilgangsrestriksjonResourceCache: ArchiveResourceCache<TilgangsrestriksjonResource>,
    skjermingshjemmelResourceCache: ArchiveResourceCache<SkjermingshjemmelResource>,
    private val messageConverter: RecordMessageConverter,
) : ConsumerSeekAware {
    private val cachesByTopic =
        listOf(administrativEnhetResourceCache, tilgangsrestriksjonResourceCache, skjermingshjemmelResourceCache)
            .associateBy { it.topic }

    // Only accessed on the consumer thread, including the synchronous idle event.
    private val assignedPartitions = mutableSetOf<TopicPartition>()
    private var replayEndOffsets: Map<TopicPartition, Long>? = null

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
        properties = ["enable.auto.commit=false"],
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
        val loading = cachesByTopic.values.filterNot { it.isReady }
        if (loading.isEmpty() || assignedPartitions.isEmpty()) return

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

    private fun resetReplay() {
        replayEndOffsets = null
        cachesByTopic.values.forEach { it.reset() }
    }
}
