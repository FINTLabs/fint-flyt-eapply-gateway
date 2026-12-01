package no.novari.flyt.eapply.gateway.instance

import no.novari.cache.FintCache
import no.novari.fint.model.resource.administrasjon.personal.PersonalressursResource
import no.novari.fint.model.resource.arkiv.noark.ArkivressursResource
import org.springframework.stereotype.Repository

@Repository
class ResourceRepository(
    private val personalressursResourceCache: FintCache<String, PersonalressursResource>,
    private val arkivressursResourceCache: FintCache<String, ArkivressursResource>,
) {
    fun getArkivressursHrefFromPersonEmail(email: String): String? {
        val normalizedEmail = email.trim().takeIf(String::isNotEmpty) ?: return null
        // shortcut: scan both caches per lookup, add indexes if measured lookup latency warrants it
        val username =
            personalressursResourceCache
                .getAllDistinct()
                .asSequence()
                .filter { resource ->
                    val emailAddress = resource.kontaktinformasjon?.epostadresse
                    emailAddress?.trim().equals(normalizedEmail, ignoreCase = true)
                }.mapNotNull { it.brukernavn?.identifikatorverdi?.trim() }
                .firstOrNull(String::isNotEmpty) ?: return null

        return arkivressursResourceCache
            .getAllDistinct()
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
