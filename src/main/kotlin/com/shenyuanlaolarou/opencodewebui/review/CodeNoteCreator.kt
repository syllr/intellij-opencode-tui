package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessions
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher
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
        val sessions = store.sessions()
        if (sessions.isNotEmpty()) {
            showDialog(project, locationLabel, locationTooltip, scope, sessions)
            return
        }

        // 工具窗从未打开 / 首次启动时 SessionsPanel 还没刷新过；先在后台加载一次 session 列表，
        // 否则目标菜单里只能看到 New session，已记住的目标也解析不出来。
        AppExecutorUtil.getAppExecutorService().execute {
            val basePath = project.basePath
            val executable = store.executable() ?: TerminalLauncher.resolveExecutable()
            val loaded = if (basePath != null && !project.isDisposed) {
                OpenCodeSessions.allSessions(basePath, executable)
            } else {
                emptyList()
            }
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                if (executable != null || loaded.isNotEmpty()) {
                    store.update(executable, loaded)
                }
                showDialog(project, locationLabel, locationTooltip, scope, store.sessions())
            }
        }
    }

    private fun showDialog(
        project: Project,
        locationLabel: String,
        locationTooltip: String,
        scope: CodeNoteScope,
        sessions: List<com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession>,
    ) {
        if (project.isDisposed) return
        val dialog = AddCodeNoteDialog(
            project = project,
            locationLabel = locationLabel,
            locationTooltip = locationTooltip,
            sessions = sessions,
        )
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
