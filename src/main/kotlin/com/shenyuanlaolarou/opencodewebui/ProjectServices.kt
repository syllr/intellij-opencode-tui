package com.shenyuanlaolarou.opencodewebui

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key

/**
 * 获取项目级服务；插件热重载后，Project 的服务容器可能仍按类名缓存着旧 ClassLoader 里的实例，
 * 直接 `project.getService(...)` 会在调用处抛 `ClassCastException`。
 *
 * 这里先按 [fallbackKey] 查找当前 ClassLoader 创建过的兜底实例；没有命中时再向平台查询，
 * 若返回的实例不是当前 ClassLoader 的类型，就创建新实例并记到 [fallbackKey] 下，保证后续调用不再触发类型转换失败。
 */
internal inline fun <reified T : Any> projectServiceOrCreate(
    project: Project,
    fallbackKey: Key<T>,
    create: () -> T,
): T {
    project.getUserData(fallbackKey)?.let { return it }
    val raw: Any? = project.getService(T::class.java)
    if (raw is T) return raw
    if (raw != null) {
        Logger.getInstance("OpenCode").warn(
            "[ProjectServices] ${T::class.java.name} 是旧插件类加载器残留实例，已改用当前插件的新实例",
        )
    }
    val created = create()
    project.putUserData(fallbackKey, created)
    return created
}
