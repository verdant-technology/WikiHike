package margin.core.vault

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Strict UTF-8. Decoding rejects malformed input instead of substituting U+FFFD, because a
 * substituted file would not encode back to the same bytes. A BOM is kept as U+FEFF in the
 * text and therefore survives a round trip. Line endings are never touched.
 */
object TextCodec {
    sealed interface Decoded {
        data class Text(val text: String) : Decoded
        data class NotUtf8(val message: String) : Decoded
    }

    fun decode(bytes: ByteArray): Decoded {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            Decoded.Text(decoder.decode(ByteBuffer.wrap(bytes)).toString())
        } catch (e: CharacterCodingException) {
            Decoded.NotUtf8(e.toString())
        }
    }

    fun encode(text: String): ByteArray = text.toByteArray(StandardCharsets.UTF_8)
}
