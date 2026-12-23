package app.stremiolite

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * A stream's link is often a doorway: each time it's opened, the add-on is asked again where the file is, a second or
 * more. A film is opened several times before its first picture (its start, its index at the end, back to the start)
 * and once per jump, so where the first one led is kept and gone to straight away. If that stops working, it's asked again.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class StickyLink(private val from: DataSource.Factory) : DataSource.Factory {
    @Volatile private var kept: Pair<Uri, Uri>? = null

    override fun createDataSource(): DataSource = Source(from.createDataSource())

    private inner class Source(private val d: DataSource) : DataSource {
        override fun open(spec: DataSpec): Long {
            val k = kept
            if (k != null && spec.uri == k.first) {
                try {
                    return d.open(spec.withUri(k.second))
                } catch (e: HttpDataSource.HttpDataSourceException) {
                    // 416: past the file's end, which the player deals with. Anything else: ask the add-on again.
                    if ((e as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 416) throw e
                    kept = null
                    if (e !is HttpDataSource.InvalidResponseCodeException) throw e
                    runCatching { d.close() }
                }
            }
            val n = d.open(spec)
            d.uri?.let { if (it != spec.uri) kept = spec.uri to it }
            return n
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = d.read(buffer, offset, length)
        override fun getUri() = d.uri
        override fun getResponseHeaders() = d.responseHeaders
        override fun addTransferListener(l: TransferListener) = d.addTransferListener(l)
        override fun close() = d.close()
    }
}
