package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.storageFailureMessage
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageFailureTest {
    @Test fun distinguishesNestedStorageErrorsFromOtherFailures() {
        val fallback = "保存失败。"
        assertEquals("存储空间不足，请释放空间后重试。",
            storageFailureMessage(IOException(IOException("No space left on device")), fallback))
        assertEquals("没有访问权限，请重新选择文件或保存位置。",
            storageFailureMessage(IOException(SecurityException()), fallback))
        assertEquals(fallback, storageFailureMessage(IOException("provider closed"), fallback))
    }
}
