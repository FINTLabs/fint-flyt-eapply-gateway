package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.record.TimestampType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.kafka.support.converter.JacksonJsonMessageConverter
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.util.Optional

class ArchiveResourceCacheTest {
    private val cache = ArchiveResourceCache("units", AdministrativEnhetResource::class.java)
    private val converter = JacksonJsonMessageConverter(JsonMapper.shared())

    @Test
    fun `a replayed record can expire and a new publication restores the options`() {
        val publishedAt = Instant.parse("2026-01-01T06:00:00Z")
        val later = publishedAt.plus(Duration.ofHours(37))

        cache.update(record(publishedAt, "{\"navn\":\"Tannlegevakt\"}"), converter)
        cache.completeReplay()
        assertThat(cache.currentValues(publishedAt).map { it.navn }).containsExactly("Tannlegevakt")

        val failure = assertThrows<ArchiveResourcesUnavailableException> { cache.currentValues(later) }
        assertThat(failure.message).contains("expired")

        cache.update(record(later, "{\"navn\":\"Tannlegevakt\"}"), converter)
        assertThat(cache.currentValues(later).map { it.navn }).containsExactly("Tannlegevakt")
    }

    @Test
    fun `a tombstone can make the list empty even after its last record has expired`() {
        val publishedAt = Instant.parse("2026-01-01T06:00:00Z")
        val later = publishedAt.plus(Duration.ofHours(37))

        cache.update(record(publishedAt, "{\"navn\":\"Tannlegevakt\"}"), converter)
        cache.completeReplay()
        assertThrows<ArchiveResourcesUnavailableException> { cache.currentValues(later) }

        cache.update(record(later, null), converter)
        assertThat(cache.currentValues(later)).isEmpty()
    }

    private fun record(
        publishedAt: Instant,
        payload: String?,
    ): ConsumerRecord<String, Any> =
        ConsumerRecord(
            cache.topic,
            0,
            0,
            publishedAt.toEpochMilli(),
            TimestampType.CREATE_TIME,
            0,
            0,
            "unit-1",
            payload,
            RecordHeaders(),
            Optional.empty(),
        )
}
