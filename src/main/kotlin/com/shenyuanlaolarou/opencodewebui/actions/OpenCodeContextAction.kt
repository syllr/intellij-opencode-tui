package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.vfs.VirtualFile
import com.shenyuanlaolarou.opencodewebui.prompt.actions.copySelectionAsPrompt
import com.shenyuanlaolarou.opencodewebui.prompt.actions.hasPromptSelection
import com.shenyuanlaolarou.opencodewebui.review.CodeNoteCreator
import com.shenyuanlaolarou.opencodewebui.review.CodeNotesPaths

/**
 * 上下文分发动作（快捷键 `Ctrl+\`）：
 * - 焦点在编辑器且有非空选区：复制选区为 prompt（Copy as Prompt）
 * - 焦点在 Project 目录树且选中了文件/目录：为选中的全部路径添加一条文件级 Code Note
 *
 * 同一动作在两个菜单里按上下文显示不同名称：
 * - 编辑器右键 `Copy / Paste Special` 子菜单：`Copy as Prompt`
 * - Project 目录树右键菜单：`Add Note for Agent (...)`（不会在目录树里显示 Copy as Prompt）
 */
internal class OpenCodeContextAction : AnAction(), DumbAware {

    // Project 视图的 VIRTUAL_FILE_ARRAY 只能在 BGT 上从 DataContext 取（2026.3 会在 EDT 访问时抛异常）
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val editor = activeEditor(e)
        if (editor != null) {
            e.presentation.text = "Copy as Prompt"
            e.presentation.isVisible = true
            e.presentation.isEnabled = hasPromptSelection(editor)
            return
        }

        val files = selectedProjectFiles(e)
        if (files.isNotEmpty()) {
            e.presentation.text = projectViewActionText(files)
            e.presentation.isVisible = true
            e.presentation.isEnabled = true
            return
        }

        e.presentation.isVisible = false
        e.presentation.isEnabled = false
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = activeEditor(e)
        if (editor != null) {
            copySelectionAsPrompt(project, editor)
            return
        }

        val files = selectedProjectFiles(e)
        if (files.isEmpty()) return
        val paths = files.map { CodeNotesPaths.projectRelativePath(project, it) }
        CodeNoteCreator.createPathNote(project, paths)
    }

    /**
     * Project 目录树右键/快捷键的 DataContext 不带 editor；编辑器上下文才提供 EDITOR。
     * Project 视图弹窗显式排除，避免极端情况下残留的 editor 抢走目录树入口。
     */
    private fun activeEditor(e: AnActionEvent): Editor? {
        if (e.place == ActionPlaces.PROJECT_VIEW_POPUP) return null
        return e.getData(CommonDataKeys.EDITOR)
    }

    private fun selectedProjectFiles(e: AnActionEvent): List<VirtualFile> {
        // Project 树里用 VIRTUAL_FILE_ARRAY 拿当前选中的文件/目录（支持多选与混合选择）
        val selected = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY) ?: return emptyList()
        return selected.filter { it.isInLocalFileSystem }
    }

    private fun projectViewActionText(files: List<VirtualFile>): String = when {
        files.size > 1 -> "Add Note for Agent (Selected Items)"
        files.single().isDirectory -> "Add Note for Agent (This Folder)"
        else -> "Add Note for Agent (This File)"
    }
}
