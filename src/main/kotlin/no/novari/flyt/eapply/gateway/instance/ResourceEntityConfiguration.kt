package no.novari.flyt.eapply.gateway.instance

import no.novari.fint.model.resource.administrasjon.personal.PersonalressursResource
import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import no.novari.flyt.cache.FlytCache
import no.novari.flyt.eapply.gateway.archive.ArchiveResourceCache
import no.novari.kafka.starter.topic.EntityTopicName
import no.novari.kafka.starter.topic.KafkaTopics
import org.apache.kafka.common.TopicPartition
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.config.ContainerPostProcessor
import org.springframework.kafka.listener.AbstractConsumerSeekAware
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.listener.ConsumerSeekAware
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.messaging.handler.annotation.Header
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.util.backoff.FixedBackOff
import java.util.Locale

@Configuration
class ResourceEntityConfiguration {
    @Bean
    fun kafkaErrorHandler(): CommonErrorHandler = DefaultErrorHandler(FixedBackOff(0, 0))

    @Bean
    fun personalressursResourceTopic(topics: KafkaTopics) = topics.entity("administrasjon-personal-personalressurs")

    @Bean
    fun arkivressursResourceTopic(topics: KafkaTopics) = topics.entity("arkiv-noark-arkivressurs")

    @Bean
    fun administrativEnhetResourceTopic(topics: KafkaTopics) = topics.entity("arkiv-noark-administrativenhet")

    @Bean
    fun tilgangsrestriksjonResourceTopic(topics: KafkaTopics) = topics.entity("arkiv-kodeverk-tilgangsrestriksjon")

    @Bean
    fun skjermingshjemmelResourceTopic(topics: KafkaTopics) = topics.entity("arkiv-kodeverk-skjermingshjemmel")

    @Bean
    fun personalressursResourceCache(): FlytCache<String, PersonalressursResource> =
        createCache(PersonalressursResource::class.java)

    @Bean
    fun arkivressursResourceCache(): FlytCache<String, ArkivressursResource> =
        createCache(ArkivressursResource::class.java)

    @Bean
    fun administrativEnhetResourceCache(administrativEnhetResourceTopic: EntityTopicName) =
        ArchiveResourceCache(administrativEnhetResourceTopic.name, AdministrativEnhetResource::class.java)

    @Bean
    fun tilgangsrestriksjonResourceCache(tilgangsrestriksjonResourceTopic: EntityTopicName) =
        ArchiveResourceCache(tilgangsrestriksjonResourceTopic.name, TilgangsrestriksjonResource::class.java)

    @Bean
    fun skjermingshjemmelResourceCache(skjermingshjemmelResourceTopic: EntityTopicName) =
        ArchiveResourceCache(skjermingshjemmelResourceTopic.name, SkjermingshjemmelResource::class.java)

    @Bean
    fun archiveResourceContainerPostProcessor():
        ContainerPostProcessor<Any, Any, ConcurrentMessageListenerContainer<Any, Any>> =
        ContainerPostProcessor { container ->
            container.containerProperties.setIdleEventInterval(1_000L)
            container.containerProperties.setIdleBeforeDataMultiplier(1.0)
            container.containerProperties.assignmentCommitOption = ContainerProperties.AssignmentCommitOption.NEVER
        }

    private fun <T : Any> createCache(resourceClass: Class<T>): FlytCache<String, T> =
        FlytCache(resourceClass.name.lowercase(Locale.ROOT))
}

@Configuration
class ResourceEntityConsumers(
    private val personalressursResourceCache: FlytCache<String, PersonalressursResource>,
    private val arkivressursResourceCache: FlytCache<String, ArkivressursResource>,
) : AbstractConsumerSeekAware() {
    @KafkaListener(topics = ["#{@personalressursResourceTopic.name}"])
    fun onPersonalressursResource(
        @Payload(required = false) resource: PersonalressursResource?,
        @Header(KafkaHeaders.RECEIVED_KEY, required = false) key: String?,
    ) = personalressursResourceCache.update(key, resource)

    @KafkaListener(topics = ["#{@arkivressursResourceTopic.name}"])
    fun onArkivressursResource(
        @Payload(required = false) resource: ArkivressursResource?,
        @Header(KafkaHeaders.RECEIVED_KEY, required = false) key: String?,
    ) = arkivressursResourceCache.update(key, resource)

    override fun onPartitionsAssigned(
        assignments: Map<TopicPartition, Long>,
        callback: ConsumerSeekAware.ConsumerSeekCallback,
    ) {
        super.onPartitionsAssigned(assignments, callback)
        callback.seekToBeginning(assignments.keys)
    }
}

/** Cached under the record key; a tombstone removes it, and a record without a key is skipped. */
internal fun <T : Any> FlytCache<String, T>.update(
    key: String?,
    resource: T?,
) {
    if (key == null) return
    if (resource == null) remove(key) else put(key, resource)
}
