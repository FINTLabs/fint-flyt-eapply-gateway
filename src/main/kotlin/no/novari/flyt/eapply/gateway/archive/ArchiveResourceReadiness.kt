package no.novari.flyt.eapply.gateway.archive

import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.HealthIndicator
import org.springframework.stereotype.Component

@Component("archiveResources")
class ArchiveResourceReadiness(
    private val caches: List<ArchiveResourceCache<*>>,
) : HealthIndicator {
    override fun health(): Health {
        val loadingTopics = caches.filter { it.replayState == ArchiveResourceReplayState.LOADING }.map { it.topic }
        if (loadingTopics.isEmpty()) return Health.up().build()

        // Only the readiness group maps LOADING to 503. The startup probe uses the overall health endpoint.
        return Health.status("LOADING").withDetail("topics", loadingTopics).build()
    }
}
