package com.glovotracker.pro.export

import com.glovotracker.pro.core.TimerKind
import com.glovotracker.pro.database.OrderFile
import com.glovotracker.pro.database.Shift
import com.glovotracker.pro.statistics.Statistics
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Sheet(val name: String, val rows: List<List<Any?>>)

object Exporter {
    private fun sec(ms: Long) = ms / 1000

    /** Datos personales (cliente, direcciones) solo se exportan si el usuario lo pide expresamente. */
    fun orderRows(orders: List<OrderFile>, includePersonal: Boolean, zone: ZoneId): List<List<Any?>> {
        val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        val header = mutableListOf<Any?>("Fecha", "ID", "Restaurante")
        if (includePersonal) header.addAll(listOf("Cliente", "Dirección recogida", "Dirección entrega"))
        header.addAll(listOf(
            "Recogida (s)", "Desplaz. restaurante (s)", "Desplaz. cliente (s)", "Entrega (s)", "Total (s)",
            "Km", "Lat restaurante", "Lon restaurante", "Lat entrega", "Lon entrega", "Completado"
        ))
        val rows = mutableListOf<List<Any?>>(header)
        for (o in orders.sortedBy { it.createdAt }) {
            val end = o.completedAt ?: o.createdAt
            val r = mutableListOf<Any?>(dt.format(Instant.ofEpochMilli(o.createdAt)), o.id, o.restaurant ?: "")
            if (includePersonal) r.addAll(listOf(o.client ?: "", o.pickupAddress ?: "", o.deliveryAddress ?: ""))
            r.addAll(listOf(
                sec(o.timers[TimerKind.PICKUP].elapsedMs(end)),
                sec(o.timers[TimerKind.TO_RESTAURANT].elapsedMs(end)),
                sec(o.timers[TimerKind.TO_CUSTOMER].elapsedMs(end)),
                sec(o.timers[TimerKind.AT_DELIVERY].elapsedMs(end)),
                sec(o.timers.totalMs(end)),
                Math.round(o.distanceM / 10.0) / 100.0,
                o.restLat, o.restLon, o.deliveryLat, o.deliveryLon,
                if (o.completedAt != null) "sí" else "no"
            ))
            rows.add(r)
        }
        return rows
    }

    fun dayRows(orders: List<OrderFile>, shifts: List<Shift>, now: Long, zone: ZoneId): List<List<Any?>> {
        val rows = mutableListOf<List<Any?>>(listOf("Jornada", "Pedidos", "Tiempo trabajado (s)", "Km", "Media por pedido (s)"))
        for (d in Statistics.byDay(orders, shifts, now, zone)) {
            rows.add(listOf(d.day.toString(), d.orders, sec(d.workedMs), Math.round(d.km * 100) / 100.0, sec(d.avgOrderMs)))
        }
        return rows
    }

    fun csv(rows: List<List<Any?>>): String =
        rows.joinToString("\r\n") { r -> r.joinToString(",") { csvCell(it) } } + "\r\n"

    private fun csvCell(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** Escribe un libro .xlsx mínimo (SpreadsheetML) sin dependencias externas. */
    fun writeXlsx(sheets: List<Sheet>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, content: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put(
                "[Content_Types].xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                    sheets.indices.joinToString("") {
                        "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                    } + "</Types>"
            )
            put(
                "_rels/.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
            )
            put(
                "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                    sheets.mapIndexed { i, s -> "<sheet name=\"${xml(s.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") +
                    "</sheets></workbook>"
            )
            put(
                "xl/_rels/workbook.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    sheets.indices.joinToString("") {
                        "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>"
                    } + "</Relationships>"
            )
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s)) }
        }
    }

    private fun sheetXml(s: Sheet): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        s.rows.forEachIndexed { ri, row ->
            sb.append("<row r=\"${ri + 1}\">")
            row.forEachIndexed { ci, v ->
                val ref = colName(ci) + (ri + 1)
                when (v) {
                    null -> {}
                    is Number -> sb.append("<c r=\"$ref\"><v>$v</v></c>")
                    else -> sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(v.toString())}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun colName(i: Int): String {
        var n = i
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }

    fun xml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it.code >= 0x20 || it == '\n' || it == '\t' || it == '\r' }
}
