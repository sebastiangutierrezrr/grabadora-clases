package com.sebastian.grabadora.recording

import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object FileNaming {
    private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm")

    /** Removes characters that are not allowed in file names. */
    fun safeName(className: String): String =
        className.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "").trim().ifEmpty { "Otra" }

    /** Returns a new file like `2026-03-02_1000_Psicología Social.m4a` inside [dir]. */
    fun newFile(dir: File, className: String, time: ZonedDateTime): File {
        val base = "${time.format(FORMAT)}_${safeName(className)}"
        var file = File(dir, "$base.m4a")
        var n = 2
        while (file.exists()) {
            file = File(dir, "${base}_$n.m4a")
            n++
        }
        return file
    }
}
