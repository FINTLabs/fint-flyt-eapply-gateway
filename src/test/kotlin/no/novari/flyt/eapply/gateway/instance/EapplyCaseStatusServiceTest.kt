package no.novari.flyt.eapply.gateway.instance

import no.novari.flyt.eapply.gateway.instance.model.CaseStatus
import no.novari.flyt.gateway.instance.HistoryClient
import no.novari.flyt.security.SourceApplication
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class EapplyCaseStatusServiceTest {
    private val historyClient: HistoryClient = mock()
    private val service = EapplyCaseStatusService(historyClient)

    @Test
    fun `returns case status when archive case id exists`() {
        whenever(historyClient.getArchiveInstanceId(SourceApplication.EAPPLY.id, "instance-1")).thenReturn("archive-1")

        assertThat(service.getCaseStatus("instance-1")).isEqualTo(CaseStatus("archive-1"))
    }

    @Test
    fun `returns null when archive case id is missing`() {
        whenever(historyClient.getArchiveInstanceId(SourceApplication.EAPPLY.id, "instance-1")).thenReturn(null)

        assertThat(service.getCaseStatus("instance-1")).isNull()
    }
}
