package com.gatar.recipedealer.capture

import com.gatar.recipedealer.share.SharedFile
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Plain text of a Word document (.docx: a ZIP with `word/document.xml`): one line per paragraph, `w:tab` as a tab,
 * `w:br` as a line break; list numbering, tables' layout and images are not kept. The old binary `.doc` is not read.
 */
object DocxText {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    fun isDocx(f: SharedFile) = f.mimeType == MIME || f.displayName?.endsWith(".docx", ignoreCase = true) == true

    /** Null when the stream is no Word document. */
    fun read(input: InputStream): String? {
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (entry.name == "word/document.xml") return parse(zip)
            }
        }
    }

    private fun parse(xml: InputStream): String {
        val out = StringBuilder()
        var inText = false
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                when (qName.substringAfter(':')) {
                    "t" -> inText = true
                    "tab" -> out.append('\t')
                    "br", "cr" -> out.append('\n')
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName.substringAfter(':')) {
                    "t" -> inText = false
                    "p" -> out.append('\n')
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText) out.appendRange(ch, start, start + length)
            }
        }
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
        // the zip stream must stay open for the parser only; wrap it so the parser cannot close it early
        factory.newSAXParser().parse(object : InputStream() {
            override fun read() = xml.read()
            override fun read(b: ByteArray, off: Int, len: Int) = xml.read(b, off, len)
        }, handler)
        return out.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
