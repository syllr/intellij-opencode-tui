package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener

/** 新打开的编辑器也要显示未发送批注的高亮和行号图标。 */
internal class CodeNotesEditorListener : EditorFactoryListener {

    override fun editorCreated(event: EditorFactoryEvent) {
        val editor = event.editor
        val project = editor.project ?: return
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                CodeNotesEditorHighlighting.getInstance(project).refreshEditor(editor)
            }
        }
    }

    override fun editorReleased(event: EditorFactoryEvent) {
        val editor = event.editor
        val project = editor.project ?: return
        if (!project.isDisposed) {
            CodeNotesEditorHighlighting.getInstance(project).forgetEditor(editor)
        }
    }
}
