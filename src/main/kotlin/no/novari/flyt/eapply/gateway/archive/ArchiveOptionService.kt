package no.novari.flyt.eapply.gateway.archive

import no.novari.fint.model.felles.basisklasser.Begrep
import no.novari.fint.model.felles.kompleksedatatyper.Periode
import no.novari.fint.model.resource.FintResource
import no.novari.fint.model.resource.arkiv.kodeverk.SkjermingshjemmelResource
import no.novari.fint.model.resource.arkiv.kodeverk.TilgangsrestriksjonResource
import no.novari.fint.model.resource.arkiv.noark.AdministrativEnhetResource
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.LocalDate
import java.time.ZoneId

private val ARCHIVE_TIME_ZONE = ZoneId.of("Europe/Oslo")

@Service
class ArchiveOptionService(
    private val administrativEnhetResourceCache: ArchiveResourceCache<AdministrativEnhetResource>,
    private val tilgangsrestriksjonResourceCache: ArchiveResourceCache<TilgangsrestriksjonResource>,
    private val skjermingshjemmelResourceCache: ArchiveResourceCache<SkjermingshjemmelResource>,
) {
    fun getAdministrativEnhetOptions(): List<ArchiveOption> {
        val today = LocalDate.now(ARCHIVE_TIME_ZONE)
        return administrativEnhetResourceCache
            .availableValues()
            .filter { it.gyldighetsperiode.includes(today) }
            .mapNotNull { resource -> resource.toOption(resource.navn) }
            .sortedBy(ArchiveOption::displayName)
    }

    fun getTilgangsrestriksjonOptions(): List<ArchiveOption> {
        val today = LocalDate.now(ARCHIVE_TIME_ZONE)
        return tilgangsrestriksjonResourceCache
            .availableValues()
            .filter { it.isSelectableOn(today) }
            .mapNotNull { resource -> resource.toOption(resource.navn, resource.kode) }
            .sortedBy(ArchiveOption::displayName)
    }

    fun getSkjermingshjemmelOptions(): List<SkjermingshjemmelOption> {
        val today = LocalDate.now(ARCHIVE_TIME_ZONE)
        return skjermingshjemmelResourceCache
            .availableValues()
            .filter { it.isSelectableOn(today) }
            .mapNotNull { resource ->
                val code = resource.kode?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val option = resource.toOption(resource.navn, code) ?: return@mapNotNull null
                SkjermingshjemmelOption(
                    technicalId = option.id,
                    functionalId = "${option.id.substringBeforeLast('/')}/$code",
                    displayName = option.displayName,
                )
            }.sortedBy(SkjermingshjemmelOption::displayName)
    }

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

private fun <T : FintResource> ArchiveResourceCache<T>.availableValues(): List<T> =
    currentValues()
        ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Archive options are still loading.")

private fun Begrep.isSelectableOn(date: LocalDate): Boolean = passiv != true && gyldighetsperiode.includes(date)

private fun Periode?.includes(date: LocalDate): Boolean {
    val startDate =
        this
            ?.start
            ?.toInstant()
            ?.atZone(ARCHIVE_TIME_ZONE)
            ?.toLocalDate()
    val endDate =
        this
            ?.slutt
            ?.toInstant()
            ?.atZone(ARCHIVE_TIME_ZONE)
            ?.toLocalDate()
    return (startDate == null || date >= startDate) && (endDate == null || date <= endDate)
}
