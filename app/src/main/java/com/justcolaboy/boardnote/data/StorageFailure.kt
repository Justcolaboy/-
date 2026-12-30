package com.justcolaboy.boardnote.data

import android.database.sqlite.SQLiteFullException
import android.system.ErrnoException
import android.system.OsConstants

internal fun storageFailureMessage(error: Throwable, fallback: String): String {
    val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
    return when {
        causes.any {
            it is SQLiteFullException || it is ErrnoException && it.errno in setOf(OsConstants.ENOSPC, OsConstants.EDQUOT) ||
                it.message?.contains("No space left on device", ignoreCase = true) == true
        } -> "存储空间不足，请释放空间后重试。"
        causes.any { it is SecurityException || it is ErrnoException && it.errno in setOf(OsConstants.EACCES, OsConstants.EPERM) } ->
            "没有访问权限，请重新选择文件或保存位置。"
        else -> fallback
    }
}
