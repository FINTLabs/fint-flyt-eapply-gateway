package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.common.PartitionInfo
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.errors.TimeoutException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.springframework.kafka.event.ListenerContainerIdleEvent
import org.springframework.kafka.listener.ConsumerSeekAware
import org.springframework.kafka.listener.MessageListenerContainer

class ArchiveResourceConsumerTest {
    private val units = ArchiveResourceCache("units", AdministrativEnhetResource::class.java)
    private val restrictions = ArchiveResourceCache("restrictions", TilgangsrestriksjonResource::class.java)
    private val grounds = ArchiveResourceCache("grounds", SkjermingshjemmelResource::class.java)
    private val consumer = ArchiveResourceConsumer(units, restrictions, grounds, mock())
    private val readiness = ArchiveResourceReadiness(listOf(units, restrictions, grounds))
    private val kafka = mock<Consumer<Any, Any>>()
    private val seekCallback = mock<ConsumerSeekAware.ConsumerSeekCallback>()

    @Test
    fun `a missing topic returns an unavailable list without blocking readiness and can recover on assignment`() {
        val initialOffsets = mapOf(TopicPartition(units.topic, 0) to 0L, TopicPartition(grounds.topic, 0) to 0L)
        whenever(kafka.endOffsets(initialOffsets.keys)).thenReturn(initialOffsets)
        whenever(kafka.partitionsFor(eq(restrictions.topic), any())).thenReturn(emptyList())
        consumer.onPartitionsAssigned(initialOffsets, seekCallback)
        idle(initialOffsets.keys)

        assertThat(readiness.health().status.code).isEqualTo("UP")
        assertThat(units.currentValues()).isEmpty()
        val failure = assertThrows<ArchiveResourcesUnavailableException> { restrictions.currentValues() }
        assertThat(failure.message).contains("topic for this archive option list is unavailable")

        val newOffsets = initialOffsets + (TopicPartition(restrictions.topic, 0) to 1L)
        whenever(kafka.endOffsets(newOffsets.keys)).thenReturn(newOffsets)
        consumer.onPartitionsAssigned(newOffsets, seekCallback)
        idle(newOffsets.keys)
        assertThat(readiness.health().status.code).isEqualTo("LOADING")

        whenever(kafka.position(TopicPartition(restrictions.topic, 0))).thenReturn(1L)
        idle(newOffsets.keys)
        assertThat(restrictions.currentValues()).isEmpty()
        assertThat(readiness.health().status.code).isEqualTo("UP")
    }

    @Test
    fun `a metadata timeout or a topic awaiting assignment keeps readiness closed`() {
        whenever(kafka.partitionsFor(eq(units.topic), any())).thenThrow(TimeoutException())
        whenever(kafka.partitionsFor(eq(restrictions.topic), any())).thenReturn(emptyList())
        whenever(kafka.partitionsFor(eq(grounds.topic), any())).thenReturn(listOf(mock<PartitionInfo>()))
        idle(emptySet())

        assertThat(readiness.health().status.code).isEqualTo("LOADING")
        assertThat(units.replayState).isEqualTo(ArchiveResourceReplayState.LOADING)
        assertThat(grounds.replayState).isEqualTo(ArchiveResourceReplayState.LOADING)
        assertThat(restrictions.replayState).isEqualTo(ArchiveResourceReplayState.TOPIC_UNAVAILABLE)
    }

    private fun idle(partitions: Set<TopicPartition>) {
        val container = mock<MessageListenerContainer>()
        whenever(container.listenerId).thenReturn("archive-resources")
        consumer.onIdle(
            ListenerContainerIdleEvent(container, container, 1_000L, "archive-resources-0", partitions, kafka, false),
        )
    }
}
