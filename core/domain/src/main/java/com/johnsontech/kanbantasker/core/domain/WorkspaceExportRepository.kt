package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob

interface WorkspaceExportRepository {
    suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob>

    suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob>

    suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink>

    suspend fun cancelExport(exportId: String): Outcome<Unit>
}
