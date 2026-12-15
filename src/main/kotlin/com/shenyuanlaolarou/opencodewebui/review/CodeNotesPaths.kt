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
        val rawPath = if (basePath == null) {
            virtualFile.path.replace('\\', '/')
        } else {
            val baseDir = LocalFileSystem.getInstance().findFileByPath(basePath)
            val relative = if (baseDir != null) {
                VfsUtilCore.getRelativePath(virtualFile, baseDir, '/')
            } else {
                runCatching {
                    File(basePath).toPath().relativize(File(virtualFile.path).toPath()).toString()
                }.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("..") }
                    ?.replace('\\', '/')
            }
            if (relative != null) relative else virtualFile.path.replace('\\', '/')
        }
        return normalizePath(rawPath, isDirectory = virtualFile.isDirectory)
    }

    /**
     * 目录路径统一以 `/` 结尾，让 agent 一眼区分文件和目录；项目根目录输出 `./`。
     * 文件路径原样返回（统一 `/` 分隔）。
     */
    fun normalizePath(path: String, isDirectory: Boolean): String {
        val normalized = path.replace('\\', '/')
        if (!isDirectory) return normalized
        if (normalized.isEmpty() || normalized == ".") return "./"
        if (normalized == "/") return "/"
        return normalized.trimEnd('/') + "/"
    }

    /** 把批注里的路径还原成绝对路径文件（目录路径末尾的 `/` 与 `./` 会被规范化）。 */
    fun resolveFile(project: Project, filePath: String): File {
        val cleaned = when {
            filePath == "/" -> "/"
            else -> filePath.trimEnd('/').ifEmpty { "." }
        }
        val file = if (cleaned == ".") {
            File(project.basePath ?: ".")
        } else {
            val raw = File(cleaned)
            if (raw.isAbsolute) raw else File(project.basePath, cleaned)
        }
        return file.toPath().normalize().toFile()
    }
}
