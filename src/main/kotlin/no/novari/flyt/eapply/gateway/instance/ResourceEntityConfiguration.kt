package no.novari.flyt.eapply.gateway.instance

import no.novari.cache.FintCache
import no.novari.cache.FintCacheManager
import no.novari.fint.model.resource.administrasjon.personal.PersonalressursResource
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import no.novari.kafka.consuming.ErrorHandlerConfiguration
import no.novari.kafka.consuming.ErrorHandlerFactory
import no.novari.kafka.consuming.ListenerConfiguration
import no.novari.kafka.consuming.ParameterizedListenerContainerFactoryService
import no.novari.kafka.topic.name.EntityTopicNameParameters
import no.novari.kafka.topic.name.TopicNamePrefixParameters
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import java.util.Locale

@Configuration
class ResourceEntityConfiguration(
    private val cacheManager: FintCacheManager,
    private val listenerFactoryService: ParameterizedListenerContainerFactoryService,
    private val errorHandlerFactory: ErrorHandlerFactory,
) {
    @Bean
    fun personalressursResourceCache(): FintCache<String, PersonalressursResource> =
        createCache(PersonalressursResource::class.java)

    @Bean
    fun arkivressursResourceCache(): FintCache<String, ArkivressursResource> =
        createCache(ArkivressursResource::class.java)

    @Bean
    fun personalressursResourceEntityConsumer(
        personalressursResourceCache: FintCache<String, PersonalressursResource>,
    ): ConcurrentMessageListenerContainer<String, PersonalressursResource> =
        createCacheConsumer(
            "administrasjon-personal-personalressurs",
            PersonalressursResource::class.java,
            personalressursResourceCache,
        )

    @Bean
    fun arkivressursResourceEntityConsumer(
        arkivressursResourceCache: FintCache<String, ArkivressursResource>,
    ): ConcurrentMessageListenerContainer<String, ArkivressursResource> =
        createCacheConsumer("arkiv-noark-arkivressurs", ArkivressursResource::class.java, arkivressursResourceCache)

    private fun <T : Any> createCache(resourceClass: Class<T>): FintCache<String, T> =
        cacheManager.createCache(resourceClass.name.lowercase(Locale.ROOT), String::class.java, resourceClass)

    private fun <T : Any> createCacheConsumer(
        resourceName: String,
        resourceClass: Class<T>,
        cache: FintCache<String, T>,
    ): ConcurrentMessageListenerContainer<String, T> {
        val listenerConfiguration =
            ListenerConfiguration
                .stepBuilder()
                .groupIdApplicationDefault()
                .maxPollRecordsKafkaDefault()
                .maxPollIntervalKafkaDefault()
                .seekToBeginningOnAssignment()
                .build()
        val errorHandlerConfiguration =
            ErrorHandlerConfiguration
                .stepBuilder<T>()
                .noRetries()
                .skipFailedRecords()
                .build()
        val topic =
            EntityTopicNameParameters
                .builder()
                .topicNamePrefixParameters(
                    TopicNamePrefixParameters
                        .stepBuilder()
                        .orgIdApplicationDefault()
                        .domainContextApplicationDefault()
                        .build(),
                ).resourceName(resourceName)
                .build()

        return listenerFactoryService
            .createRecordListenerContainerFactory(
                resourceClass,
                cache::applyResourceRecord,
                listenerConfiguration,
                errorHandlerFactory.createErrorHandler(errorHandlerConfiguration),
            ).createContainer(topic)
    }
}

internal fun <T : Any> FintCache<String, T>.applyResourceRecord(record: ConsumerRecord<String, T>) {
    val key = record.key() ?: return
    val resource = record.value()
    if (resource == null) {
        remove(key)
    } else {
        put(key, resource)
    }
}
