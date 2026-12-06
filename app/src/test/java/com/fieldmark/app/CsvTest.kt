package com.fieldmark.app

import com.fieldmark.app.data.Backup
import com.fieldmark.app.data.EbirdImport
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class CsvTest {
    private fun parse(text: String) = EbirdImport.parseCsv(text.reader())

    @Test
    fun plainRows() {
        assertEquals(
            listOf(listOf("Submission ID", "Common Name", "Count"), listOf("S1", "American Robin", "3")),
            parse("Submission ID,Common Name,Count\r\nS1,American Robin,3\r\n"),
        )
    }

    @Test
    fun quotedCommasQuotesAndNewlines() {
        val rows = parse("a,b,c\n\"Smith's Pond, east side\",\"He said \"\"chip\"\"\",\"line one\nline two\"\n")
        assertEquals(listOf("Smith's Pond, east side", "He said \"chip\"", "line one\nline two"), rows[1])
    }

    @Test
    fun emptyFieldsAndMissingFinalNewline() {
        assertEquals(listOf(listOf("x", "", "z"), listOf("", "", "")), parse("x,,z\n,,"))
    }

    @Test
    fun writerRoundTrips() {
        val rows = listOf(listOf("Name", "Notes"), listOf("Le Conte's Sparrow", "In \"tall\" grass,\nnear the levee"))
        val out = ByteArrayOutputStream()
        Backup.writeCsv(rows, out)
        assertEquals(rows, parse(out.toString(Charsets.UTF_8)))
    }
}
