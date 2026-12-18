package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.resource.FintResource
import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import no.novari.flyt.cache.FlytCache
import org.springframework.stereotype.Service

@Service
class ArchiveOptionService(
    private val administrativEnhetResourceCache: FlytCache<String, AdministrativEnhetResource>,
    private val tilgangsrestriksjonResourceCache: FlytCache<String, TilgangsrestriksjonResource>,
    private val skjermingshjemmelResourceCache: FlytCache<String, SkjermingshjemmelResource>,
) {
    fun getAdministrativEnhetOptions(): List<ArchiveOption> =
        administrativEnhetResourceCache
            .distinctValues()
            .mapNotNull { resource -> resource.toOption(resource.navn) }
            .sortedBy(ArchiveOption::displayName)

    fun getTilgangsrestriksjonOptions(): List<ArchiveOption> =
        tilgangsrestriksjonResourceCache
            .distinctValues()
            .mapNotNull { resource -> resource.toOption(resource.navn, resource.kode) }
            .sortedBy(ArchiveOption::displayName)

    fun getSkjermingshjemmelOptions(): List<SkjermingshjemmelOption> =
        skjermingshjemmelResourceCache
            .distinctValues()
            .mapNotNull { resource ->
                val code = resource.kode?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val option = resource.toOption(resource.navn, code) ?: return@mapNotNull null
                SkjermingshjemmelOption(
                    technicalId = option.id,
                    functionalId = "${option.id.substringBeforeLast('/')}/$code",
                    displayName = option.displayName,
                )
            }.sortedBy(SkjermingshjemmelOption::displayName)

    private fun FintResource.toOption(
        name: String?,
        code: String? = null,
    ): ArchiveOption? {
        val label = name?.takeIf(String::isNotBlank) ?: return null
        val systemIdLink =
            selfLinks.orEmpty().firstNotNullOfOrNull { link ->
                link.href?.takeIf { href ->
                    href.substringBeforeLast('/').endsWith("/systemid") && href.substringAfterLast('/').isNotBlank()
                }
            } ?: return null
        val codePrefix = code?.takeIf(String::isNotBlank)?.let { "[$it] " }.orEmpty()
        return ArchiveOption(systemIdLink, "$codePrefix$label #${systemIdLink.substringAfterLast('/')}")
    }
}
