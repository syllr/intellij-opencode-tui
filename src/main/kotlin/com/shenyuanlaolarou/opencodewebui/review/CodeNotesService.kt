package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 项目级的待发送代码批注存储（纯内存，随项目生命周期存在）。
 *
 * 不使用静态全局可变状态；所有修改都在 EDT 上调用，监听器回调通知界面刷新。
 */
@Service(Service.Level.PROJECT)
internal class CodeNotesService {

    private val notes = CopyOnWriteArrayList<CodeNote>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun all(): List<CodeNote> = notes.toList()

    fun add(note: CodeNote) {
        notes.add(note)
        notifyListeners()
    }

    fun remove(id: String) {
        if (notes.removeIf { it.id == id }) notifyListeners()
    }

    fun removeAll(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        if (notes.removeIf { it.id in idSet }) notifyListeners()
    }

    fun clear() {
        if (notes.isEmpty()) return
        notes.clear()
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { it() }
    }

    companion object {
        fun getInstance(project: Project): CodeNotesService =
            project.getService(CodeNotesService::class.java)
    }
}
