package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceExportRepository
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class WorkspaceExportDataSource(
    private val api: KanbanApiService,
    private val support: RepositorySupport,
) : WorkspaceExportRepository {
    override suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob> =
        support.call { api.createWorkspaceExport(workspaceId) }

    override suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob> = support.call { api.workspaceExport(exportId) }

    override suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink> =
        support.call { api.workspaceExportDownloadLink(exportId) }

    override suspend fun cancelExport(exportId: String): Outcome<Unit> = support.call { api.cancelWorkspaceExport(exportId) }
}
