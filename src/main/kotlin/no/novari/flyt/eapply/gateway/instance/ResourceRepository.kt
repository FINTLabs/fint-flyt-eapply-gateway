package no.novari.flyt.eapply.gateway.instance

import no.novari.fint.model.resource.administrasjon.personal.PersonalressursResource
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import no.novari.flyt.cache.FlytCache
import org.springframework.stereotype.Repository

@Repository
class ResourceRepository(
    private val personalressursResourceCache: FlytCache<String, PersonalressursResource>,
    private val arkivressursResourceCache: FlytCache<String, ArkivressursResource>,
) {
    fun getArkivressursHrefFromPersonEmail(email: String): String? {
        val normalizedEmail = email.trim().takeIf(String::isNotEmpty) ?: return null
        // shortcut: scan both caches per lookup, add indexes if measured lookup latency warrants it
        val username =
            personalressursResourceCache
                .distinctValues()
                .asSequence()
                .filter { resource ->
                    val emailAddress = resource.kontaktinformasjon?.epostadresse
                    emailAddress?.trim().equals(normalizedEmail, ignoreCase = true)
                }.mapNotNull { it.brukernavn?.identifikatorverdi?.trim() }
                .firstOrNull(String::isNotEmpty) ?: return null

        return arkivressursResourceCache
            .distinctValues()
            .asSequence()
            .firstNotNullOfOrNull { resource ->
                resource.selfLinks?.firstOrNull()?.href?.takeIf(String::isNotBlank)?.takeIf {
                    resource.personalressurs.orEmpty().any { link ->
                        link.href?.substringAfterLast('/')?.equals(username, ignoreCase = true) == true
                    }
                }
            }
    }
}
