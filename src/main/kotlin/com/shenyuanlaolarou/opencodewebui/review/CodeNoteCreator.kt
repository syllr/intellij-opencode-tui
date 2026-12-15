package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.project.Project
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import java.util.UUID

/** 打开 Add Note 弹窗并创建一条代码批注（右键/浮动条动作与 gutter 悬停图标共用）。 */
internal object CodeNoteCreator {

    fun createNote(
        project: Project,
        filePath: String,
        startLine: Int,
        endLine: Int,
        quotedCode: String,
    ) {
        val sessions = OpenCodeSessionsStore.getInstance(project).sessions()
        val lineLabel = if (startLine == endLine) "line $startLine" else "lines $startLine-$endLine"
        val dialog = AddCodeNoteDialog(
            project = project,
            filePath = filePath,
            lineLabel = lineLabel,
            sessions = sessions,
        )
        if (!dialog.showAndGet()) return
        val noteText = dialog.noteText().trim()
        if (noteText.isEmpty()) return

        val targetSession = (dialog.selectedChoice() as? AddCodeNoteDialog.TargetChoice.Session)?.session
        val note = CodeNote(
            id = UUID.randomUUID().toString(),
            filePath = filePath,
            startLine = startLine,
            endLine = endLine,
            quotedCode = quotedCode,
            text = noteText,
            targetSessionId = targetSession?.id,
            targetSessionTitle = targetSession?.title,
        )
        CodeNotesService.getInstance(project).add(note)
        CodeNotesEditorHighlighting.getInstance(project)
    }
}
