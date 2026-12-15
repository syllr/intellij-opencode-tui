package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile

/**
 * 编辑器右键菜单动作：给选中的代码添加一条批注，等待在 OpenCode 工具窗的 Code Notes 页发送给 agent。
 *
 * 也可以直接在 IDE 自带的 diff 查看器里选中代码使用。
 */
internal class AddCodeNoteAction : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR)
        val project = e.getData(CommonDataKeys.PROJECT)
        e.presentation.isEnabledAndVisible = project != null && editor != null && hasSelection(editor)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.getData(CommonDataKeys.PROJECT) ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        if (!hasSelection(editor)) return

        val document = editor.document
        val selectionModel = editor.selectionModel
        val startOffset = selectionModel.selectionStart
        val endOffset = selectionModel.selectionEnd
        // 保留原始缩进，渲染发送时再统一 trimIndent，避免首行缩进被提前裁掉导致代码块错位
        val quotedCode = document.getText(TextRange(startOffset, endOffset))
        if (quotedCode.isBlank()) return

        val virtualFile = resolveVirtualFile(e, document) ?: return
        val filePath = CodeNotesPaths.projectRelativePath(project, virtualFile)
        val (startLine, endLine) = CodeNoteText.lineRange(document.text, startOffset, endOffset)
        CodeNoteCreator.createNote(project, filePath, startLine, endLine, quotedCode)
    }

    private fun hasSelection(editor: Editor): Boolean =
        editor.selectionModel.hasSelection() && editor.selectionModel.selectedText?.isNotBlank() == true

    private fun resolveVirtualFile(
        e: AnActionEvent,
        document: com.intellij.openapi.editor.Document,
    ): VirtualFile? {
        val fromContext = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?.takeIf { it.isInLocalFileSystem && !it.isDirectory }
        if (fromContext != null) return fromContext
        val fromDocument = FileDocumentManager.getInstance().getFile(document)
            ?.takeIf { it.isInLocalFileSystem && !it.isDirectory }
        if (fromDocument != null) return fromDocument
        return null
    }


}
