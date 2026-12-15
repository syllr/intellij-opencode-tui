package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

/** 批注使用的文件路径：项目内转相对路径（`/` 分隔），项目外保留绝对路径。 */
internal object CodeNotesPaths {

    fun projectRelativePath(project: Project, virtualFile: VirtualFile): String {
        val basePath = project.basePath
            ?: return virtualFile.path.replace('\\', '/')
        val baseDir = LocalFileSystem.getInstance().findFileByPath(basePath)
        if (baseDir != null) {
            val relative = VfsUtilCore.getRelativePath(virtualFile, baseDir, '/')
            if (relative != null) return relative
        } else {
            val relative = runCatching {
                File(basePath).toPath().relativize(File(virtualFile.path).toPath()).toString()
            }.getOrNull()
            if (!relative.isNullOrBlank() && !relative.startsWith("..")) {
                return relative.replace('\\', '/')
            }
        }
        return virtualFile.path.replace('\\', '/')
    }

    /** 把批注里的路径还原成绝对路径文件。 */
    fun resolveFile(project: Project, filePath: String): File {
        val file = File(filePath)
        return if (file.isAbsolute) file else File(project.basePath, filePath)
    }
}
