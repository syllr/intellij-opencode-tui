package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.project.Project
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import java.util.UUID

/** 打开 Add Note 弹窗并创建一条代码批注（编辑器选区 / gutter 悬停 / Project 目录树共用）。 */
internal object CodeNoteCreator {

    fun createNote(
        project: Project,
        filePath: String,
        startLine: Int,
        endLine: Int,
        quotedCode: String,
    ) {
        val lineLabel = if (startLine == endLine) "line $startLine" else "lines $startLine-$endLine"
        create(
            project = project,
            locationLabel = "$filePath: $lineLabel",
            locationTooltip = "$filePath: $lineLabel",
            scope = CodeNoteScope.Lines(filePath, startLine, endLine, quotedCode),
        )
    }

    /** Project 目录树选中文件/目录后创建路径级批注；目录路径必须以 `/` 结尾。 */
    fun createPathNote(project: Project, paths: List<String>) {
        val cleaned = paths.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (cleaned.isEmpty()) return

        val summary = if (cleaned.size == 1) {
            cleaned.first()
        } else {
            val preview = cleaned.take(3).joinToString(", ")
            val suffix = if (cleaned.size > 3) ", …" else ""
            "${cleaned.size} paths: $preview$suffix"
        }
        val tooltip = cleaned.joinToString("\n")
        create(
            project = project,
            locationLabel = summary,
            locationTooltip = tooltip,
            scope = CodeNoteScope.Paths(cleaned),
        )
    }

    private fun create(
        project: Project,
        locationLabel: String,
        locationTooltip: String,
        scope: CodeNoteScope,
    ) {
        val store = OpenCodeSessionsStore.getInstance(project)
        showDialog(project, locationLabel, locationTooltip, scope, store)
    }

    private fun showDialog(
        project: Project,
        locationLabel: String,
        locationTooltip: String,
        scope: CodeNoteScope,
        store: OpenCodeSessionsStore,
    ) {
        if (project.isDisposed) return
        val dialog = AddCodeNoteDialog(
            project = project,
            locationLabel = locationLabel,
            locationTooltip = locationTooltip,
            sessions = store.sessions(),
        )
        // 先用缓存立即展示弹窗，同时后台刷新一次；完成后更新目标菜单，避免 CLI 慢时阻塞弹窗
        store.refreshNow {
            if (!project.isDisposed && dialog.isShowing) dialog.updateSessions(store.sessions())
        }
        if (!dialog.showAndGet()) return
        val noteText = dialog.noteText().trim()
        if (noteText.isEmpty()) return

        val targetSession = (dialog.selectedChoice() as? AddCodeNoteDialog.TargetChoice.Session)?.session
        val note = CodeNote(
            id = UUID.randomUUID().toString(),
            scope = scope,
            text = noteText,
            targetSessionId = targetSession?.id,
            targetSessionTitle = targetSession?.title,
        )
        CodeNotesService.getInstance(project).add(note)
        CodeNotesEditorHighlighting.getInstance(project)
        if (dialog.submitMode() == AddCodeNoteDialog.SubmitMode.SendNow) {
            CodeNotesSender.send(project, listOf(note), targetSession)
        }
    }
}
