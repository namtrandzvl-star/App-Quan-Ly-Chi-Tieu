package vn.namtran.chitieu

import java.io.DataInputStream

internal object StatementCore {
    init {
        val testLibrary = System.getProperty("statement.core.library")
        if (testLibrary == null) {
            System.loadLibrary("statement_core")
        } else {
            System.load(testLibrary)
        }
    }

    // Big-endian counts, followed by direction, amount and length-prefixed UTF-8 fields for each row.
    fun read(csv: String): DataInputStream =
        DataInputStream(parse(csv.encodeToByteArray(), MAX_TRACKED_AMOUNT).inputStream())

    @JvmStatic private external fun parse(csv: ByteArray, maxAmount: Long): ByteArray
    @JvmStatic external fun reconcile(batch: ByteArray): ByteArray
}

internal fun DataInputStream.readStatementText(): String {
    val size = readInt()
    check(size in 0..available())
    if (size == 0) return ""
    return ByteArray(size).also { readFully(it) }.decodeToString()
}
