// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.data.base

import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Only this approved, offline pack can initialize a profile. */
internal object IntegratedProfile {
    const val digest = "0bddb1eb4d312690c7a82caa457a5fbd778f4902b5bdfda4096004e2e249b9ce"
    const val scheme = "rime_qiuqiu"
    private const val action = "option: com.osfans.trime.qiuqiu"
    private const val theme = "Rime_QiuQiu.trime.yaml"

    fun localName(path: String): String {
        require(path.startsWith("RimeQQ/"))
        val name = path.removePrefix("RimeQQ/")
        require(name.split('/').all { it.isNotBlank() && it != "." && it != ".." && '\\' !in it })
        require(name.substringBefore('/') !in setOf("build", "sync", "installation.yaml", "user.yaml"))
        require(".userdb" !in name && !name.endsWith(".apk"))
        return name
    }

    fun adaptTheme(text: String, applicationId: String): String =
        text.replace(action, "option: $applicationId")

    fun install(root: File, applicationId: String, open: () -> InputStream) {
        val marker = root.resolve(".integrated-v1")
        val required = listOf(theme, "default.custom.yaml", "$scheme.schema.yaml", "lua/$scheme.lua",
            "rime_ice.dict.yaml", "cn_dicts/qiuqiu_common.dict.yaml", "cn_dicts/qiuqiu_tax.dict.yaml")
        if (marker.isFile && marker.readText() == digest &&
            required.all { root.resolve(it).isFile }
        ) return
        root.mkdirs()
        val work = root.resolve(".integrated-stage")
        if (work.exists()) check(work.deleteRecursively())
        check(work.mkdir())
        try {
            val archive = work.resolve("profile.zip")
            val sha = MessageDigest.getInstance("SHA-256")
            DigestInputStream(open().buffered(), sha).use { input ->
                archive.outputStream().use { input.copyTo(it) }
            }
            check(sha.digest().joinToString("") { "%02x".format(it) } == digest)
            val files = mutableSetOf<String>()
            var size = 0L
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = localName(entry.name)
                    check(!entry.isDirectory && files.add(name))
                    val file = work.resolve(name)
                    file.parentFile!!.mkdirs()
                    file.outputStream().use { size += zip.copyTo(it) }
                    zip.closeEntry()
                }
            }
            check(size == 47531048L && files.size == 43 && files.containsAll(required))
            work.resolve(theme).also { it.writeText(adaptTheme(it.readText(), applicationId)) }
            // A killed install resumes on next start. No live user files are replaced.
            for (name in files) {
                val target = root.resolve(name)
                if (target.isFile) continue
                target.parentFile!!.mkdirs()
                check(work.resolve(name).renameTo(target))
            }
            marker.writeText(digest)
        } finally {
            work.deleteRecursively()
        }
    }
}
