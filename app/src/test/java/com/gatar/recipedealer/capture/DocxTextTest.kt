package com.gatar.recipedealer.capture

import com.gatar.recipedealer.share.SharedFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxTextTest {
    private fun docx(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
        <w:p><w:r><w:t>Pierogi</w:t></w:r><w:r><w:t xml:space="preserve"> ruskie</w:t></w:r></w:p>
        <w:p></w:p><w:p></w:p><w:p></w:p>
        <w:p><w:r><w:t>Składniki:</w:t></w:r></w:p>
        <w:p><w:r><w:t>mąka</w:t><w:tab/><w:t>500 g</w:t></w:r></w:p>
        <w:p><w:r><w:t>ziemniaki</w:t><w:br/><w:t>ser &amp; cebula</w:t></w:r></w:p>
        </w:body></w:document>"""

    @Test
    fun readsParagraphsTabsAndBreaks() {
        val text = DocxText.read(ByteArrayInputStream(docx("[Content_Types].xml" to "<Types/>", "word/document.xml" to document)))
        assertEquals("Pierogi ruskie\n\nSkładniki:\nmąka\t500 g\nziemniaki\nser & cebula", text)
    }

    @Test
    fun zipWithoutDocumentIsNull() {
        assertNull(DocxText.read(ByteArrayInputStream(docx("a.txt" to "x"))))
    }

    @Test
    fun recognisesDocxByTypeOrName() {
        assertTrue(DocxText.isDocx(SharedFile("u", DocxText.MIME, null)))
        assertTrue(DocxText.isDocx(SharedFile("u", "application/octet-stream", "Przepis.DOCX")))
        assertFalse(DocxText.isDocx(SharedFile("u", "application/msword", "Przepis.doc")))
    }
}
