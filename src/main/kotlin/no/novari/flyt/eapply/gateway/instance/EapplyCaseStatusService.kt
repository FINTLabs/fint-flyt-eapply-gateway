package no.novari.flyt.eapply.gateway.instance

import no.novari.flyt.eapply.gateway.instance.model.CaseStatus
import no.novari.flyt.gateway.instance.HistoryClient
import no.novari.flyt.security.SourceApplication
import org.springframework.stereotype.Service

@Service
class EapplyCaseStatusService(
    private val historyClient: HistoryClient,
) {
    fun getCaseStatus(sourceApplicationInstanceId: String): CaseStatus? =
        historyClient
            .getArchiveInstanceId(SourceApplication.EAPPLY.id, sourceApplicationInstanceId)
            ?.let { CaseStatus(archiveCaseId = it) }
}
