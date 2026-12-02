package br.geomaps.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XmlSecurityTest {

    @Test
    fun rejectsDoctypeAndXxePayload() {
        val xxe = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [
              <!ENTITY xxe SYSTEM "file:///etc/passwd">
            ]>
            <kml><Document><name>&xxe;</name></Document></kml>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        assertThrows(Exception::class.java) {
            Xml.parse(xxe)
        }
    }

    @Test
    fun parsesValidKmlDocumentNormally() {
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2">
              <Document>
                <name>Projeto Teste</name>
                <Placemark>
                  <name>Ponto 1</name>
                  <Point><coordinates>-47.88,-15.79,1050</coordinates></Point>
                </Placemark>
              </Document>
            </kml>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val doc = Xml.parse(kml)
        val nameEl = Xml.descendants(doc.documentElement, "name").first()
        assertEquals("Projeto Teste", Xml.text(nameEl))
    }
}
