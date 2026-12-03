package com.hfad.starlit.adapter

import com.hfad.starlit.webapp.project.WebAppProjectDataFiles
import com.hfad.starlit.webapp.project.WebAppProjectResolver
import com.hfad.starlit.webapp.project.WebAppProjectSnapshot
import com.hfad.starlit.webapp.project.WebAppProjectSnapshotKind
import com.hfad.starlit.webapp.runtime.WebProjectContentServer
import com.hfad.starlit.webapp.runtime.WebProjectFileScanner
import java.io.File

internal data class ChatWebPreviewIdentity(
    val contentRoot: String,
    val entryUrl: String,
    val kind: WebAppProjectSnapshotKind,
    val version: Long?,
    val contentRevision: String
)

internal data class ChatWebPreview(
    val snapshot: WebAppProjectSnapshot,
    val contentServer: WebProjectContentServer?,
    val entryUrl: String,
    val identity: ChatWebPreviewIdentity?
) {
    companion object {
        fun prepare(htmlPath: String): ChatWebPreview {
            val snapshot = WebAppProjectResolver.resolve(File(htmlPath))
            val managed = snapshot.kind != WebAppProjectSnapshotKind.LEGACY
            // Content-derived revisions also detect edits within the same draft/release path.
            val server = if (managed) WebProjectContentServer.create(
                projectRoot = snapshot.contentRoot,
                entryFile = snapshot.entryFile,
                projectId = snapshot.manifest.projectId
            ) else null
            val entryUrl = server?.entryUrl ?: "file://${snapshot.entryFile.absolutePath}"
            val revision = server?.revision ?: runCatching {
                val stateFile = WebAppProjectDataFiles.dataFileForHtml(snapshot.entryFile).canonicalFile
                val files = WebProjectFileScanner.scanProject(snapshot.contentRoot, WebProjectContentServer.Limits())
                    .filterNot { it.file == stateFile }
                WebProjectFileScanner.computeRevision(files)
            }.getOrNull()
            // Legacy directories outside scanner limits remain usable, but are not deduplicated.
            val identity = revision?.let {
                ChatWebPreviewIdentity(snapshot.contentRoot.canonicalPath, entryUrl,
                    snapshot.kind, snapshot.version, it)
            }
            return ChatWebPreview(snapshot, server, entryUrl, identity)
        }
    }
}
