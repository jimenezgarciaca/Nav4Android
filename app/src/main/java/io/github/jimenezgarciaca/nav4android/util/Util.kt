package io.github.jimenezgarciaca.nav4android.util

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Function
import java.util.function.Predicate

object Util {
    @JvmStatic
    fun <T> distinctByKey(keyExtractor: Function<in T, Any>): Predicate<T> {
        val uniqueMap = ConcurrentHashMap<Any, Boolean>()
        return Predicate { t -> uniqueMap.putIfAbsent(keyExtractor.apply(t), true) == null }
    }

    @JvmStatic
    fun toPascalCase(name: String?): String? {
        if (name.isNullOrEmpty()) return name
        val pascalCase = StringBuilder()
        var toUpper = false
        name.forEachIndexed { index, c ->
            when {
                index == 0 -> pascalCase.append(c.uppercaseChar())
                c == '_' -> toUpper = true
                toUpper -> {
                    pascalCase.append(c.uppercaseChar())
                    toUpper = false
                }
                else -> pascalCase.append(c)
            }
        }
        return pascalCase.toString()
    }

    @JvmStatic
    fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
}
