package com.runmoni.app.domain

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** Decode independent sections of a single UTF-8 GPX track or route. Never join disconnected segments.
 * No metadata, file URIs, timestamps or imported distances are retained. */
internal object CourseGpx {
    private const val LIMIT = 2 * 1024 * 1024
    private val namespaces = setOf("", "http://www.topografix.com/GPX/1/0", "http://www.topografix.com/GPX/1/1")
    private val number = Regex("[+-]?[0-9]{1,3}(?:\\.[0-9]{1,16})?")

    fun read(input: InputStream): TurnRoute = requireNotNull(parse(input).single())

    fun sections(input: InputStream): List<TurnRoute> =
        parse(input).filterNotNull().also { require(it.isNotEmpty()) }

    private fun parse(input: InputStream): List<TurnRoute?> {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(n > 0 && out.size()+n <= LIMIT)
            out.write(buffer,0,n)
        }
        val raw = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString().removePrefix("\uFEFF")
        // Preflight decoded characters before passing exactly this Reader to either Android
        // or JDK SAX. Decoder rejects malformed UTF-8. Do not rely on optional SAX flags.
        require("<!DOCTYPE" !in raw && "<!ENTITY" !in raw && '\u0000' !in raw)
        val sections = mutableListOf<MutableList<TrackPoint>>()
        var pointCount = 0
        val path = mutableListOf<String>()
        val parser = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            isValidating = false
        }.newSAXParser()
        parser.parse(InputSource(StringReader(raw)), object : DefaultHandler() {
            private var namespace = ""
            private var tracks = 0

            private var tags = 0
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw IllegalArgumentException("external entity")
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                require(++tags <= 100000 && path.size < 24 && attributes.length <= 64)
                if (path.isEmpty()) {
                    require(localName == "gpx" && uri in namespaces)
                    namespace = uri
                }
                path.add(if (uri == namespace) localName else "")
                when (path) {
                    listOf("gpx","trk"), listOf("gpx","rte") -> require(++tracks == 1)
                    listOf("gpx","trk","trkseg") -> {
                        require(sections.size < 128)
                        sections.add(mutableListOf())
                    }
                    listOf("gpx","rte","rtept"), listOf("gpx","trk","trkseg","trkpt") -> {
                        require(++pointCount <= TurnRoute.MAX_VERTICES)
                        if (path[1] == "rte" && sections.isEmpty()) sections.add(mutableListOf())
                        val points = sections.last()
                        fun value(key: String): Double {
                            val s = requireNotNull(attributes.getValue("",key))
                            require(number.matches(s))
                            return s.toDouble()
                        }
                        points += TrackPoint(points.size,value("lat"),value("lon"),0f,points.size.toLong())
                    }
                }
            }
            override fun endElement(uri: String, localName: String, qName: String) {
                path.removeAt(path.lastIndex)
            }
        })
        return sections.map { TurnRoute.planned("",it) }
    }
}
