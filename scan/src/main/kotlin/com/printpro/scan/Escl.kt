package com.printpro.scan

import com.printpro.core.model.ScanColor
import com.printpro.core.model.ScanProtocol
import com.printpro.core.model.ScanSettings
import com.printpro.core.model.ScannerInfo
import java.net.URI
import kotlin.math.roundToInt

/**
 * eSCL ("AirScan"), the driverless scan protocol of AirPrint/Mopria devices:
 * GET {base}/ScannerCapabilities, POST {base}/ScanJobs, GET {job}/NextDocument, DELETE {job}.
 * Lengths are in 1/300 inch.
 */
class EsclScanner(val baseUrl: String, private val http: Http = Http(), private val sleep: (Long) -> Unit = { Thread.sleep(it) }) {

    fun capabilities(): ScannerInfo {
        val r = http.get("$baseUrl/ScannerCapabilities")
        com.printpro.core.Diag.log("scan", "eSCL $baseUrl/ScannerCapabilities -> HTTP ${r.code}: ${r.text.take(if (r.code == 200) 4000 else 300)}")
        if (r.code != 200) throw ScanException("not_escl", "ScannerCapabilities: HTTP ${r.code}")
        return parseCapabilities(baseUrl, r.body)
    }

    /** "Idle", "Processing", "Testing" or "Stopped" when the scanner reports it. */
    fun state(): String? = try {
        val r = http.get("$baseUrl/ScannerStatus")
        if (r.code == 200) Xml.text(Xml.parse(r.body), "State") else null
    } catch (e: Exception) { null }

    /** Scans one page from the glass and returns the JPEG bytes. */
    fun scan(info: ScannerInfo, s: ScanSettings, timeoutMs: Long = 180_000): ByteArray {
        if (state()?.equals("Processing", ignoreCase = true) == true) throw ScanException("busy", "Scanner is busy")
        val body = scanSettingsXml(info, s).toByteArray(Charsets.UTF_8)
        val created = http.post("$baseUrl/ScanJobs", body, "text/xml")
        com.printpro.core.Diag.log("scan", "eSCL ScanJobs -> HTTP ${created.code} Location=${created.header("Location")} ${if (created.code >= 300) created.text.take(1500) else ""}")
        when (created.code) {
            201, 200 -> {}
            503 -> throw ScanException("busy", "Scanner is busy (503)")
            409 -> throw ScanException("busy", "Scanner refused the job (409)")
            else -> throw ScanException("job_refused", "ScanJobs: HTTP ${created.code} ${created.text.take(200)}")
        }
        val location = created.header("Location") ?: throw ScanException("job_refused", "No job location")
        val jobUrl = URI(baseUrl + "/").resolve(location).toString().trimEnd('/')
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            var image: ByteArray? = null
            while (image == null) {
                val r = http.get("$jobUrl/NextDocument")
                when (r.code) {
                    200 -> if (r.body.isNotEmpty()) image = r.body
                    503 -> {}
                    404 -> throw ScanException("no_image", "Job finished without an image")
                    else -> throw ScanException("job_failed", "NextDocument: HTTP ${r.code}")
                }
                if (image == null) {
                    if (System.currentTimeMillis() > deadline) throw ScanException("timeout", "Scan took too long")
                    sleep(800)
                }
            }
            return requireNotNull(image)
        } finally {
            // Tell the device we are done; harmless if the job already ended.
            try { http.delete(jobUrl) } catch (_: Exception) {}
        }
    }

    companion object {
        private const val UNITS_PER_MM = 300.0 / 25.4

        fun parseCapabilities(baseUrl: String, xml: ByteArray): ScannerInfo {
            val doc = Xml.parse(xml)
            val platen = Xml.first(doc, "PlatenInputCaps") ?: Xml.first(doc, "Platen") ?: doc
            val maxW = Xml.text(platen, "MaxWidth")?.toDoubleOrNull()
            val maxH = Xml.text(platen, "MaxHeight")?.toDoubleOrNull()
            val modes = Xml.texts(platen, "ColorMode").toSet()
            val colors = buildList {
                if (modes.isEmpty() || modes.any { it.startsWith("RGB") }) add(ScanColor.COLOR)
                if (modes.isEmpty() || modes.any { it.startsWith("Grayscale") }) add(ScanColor.GRAY)
                // Black and white is made on the phone from a grey scan, so it is always available with grey.
                if (modes.isEmpty() || modes.any { it.startsWith("Grayscale") || it.startsWith("BlackAndWhite") }) add(ScanColor.BW)
            }
            val res = (Xml.all(platen, "DiscreteResolution").mapNotNull { Xml.text(it, "XResolution")?.toIntOrNull() } +
                Xml.all(platen, "ResolutionRange").flatMap { rr ->
                    val min = Xml.text(rr, "Min")?.toIntOrNull() ?: return@flatMap emptyList()
                    val max = Xml.text(rr, "Max")?.toIntOrNull() ?: return@flatMap emptyList()
                    listOf(75, 100, 150, 200, 300, 600, 1200).filter { it in min..max }
                }).distinct().sorted()
            return ScannerInfo(
                protocol = ScanProtocol.ESCL,
                url = baseUrl,
                name = Xml.text(doc, "MakeAndModel"),
                resolutions = res.ifEmpty { listOf(75, 150, 300, 600) },
                colors = colors.ifEmpty { listOf(ScanColor.COLOR, ScanColor.GRAY, ScanColor.BW) },
                maxWidthMm = maxW?.let { it / UNITS_PER_MM } ?: 216.0,
                maxHeightMm = maxH?.let { it / UNITS_PER_MM } ?: 297.0,
            )
        }

        /** The nearest resolution the scanner supports, never below what was asked when possible. */
        fun pickResolution(info: ScannerInfo, wanted: Int): Int {
            val r = info.resolutions.ifEmpty { return wanted }
            return r.filter { it >= wanted }.minOrNull() ?: r.max()
        }

        fun scanSettingsXml(info: ScannerInfo, s: ScanSettings): String {
            val (wMm, hMm) = s.area.sizeOn(info)
            val w = (wMm * UNITS_PER_MM).roundToInt()
            val h = (hMm * UNITS_PER_MM).roundToInt()
            val dpi = pickResolution(info, s.dpi)
            val mode = when (s.color) { ScanColor.COLOR -> "RGB24"; ScanColor.GRAY, ScanColor.BW -> "Grayscale8" }
            return """<?xml version="1.0" encoding="UTF-8"?>
<scan:ScanSettings xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
  <pwg:Version>2.0</pwg:Version>
  <pwg:ScanRegions pwg:MustHonor="false">
    <pwg:ScanRegion>
      <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>
      <pwg:XOffset>0</pwg:XOffset>
      <pwg:YOffset>0</pwg:YOffset>
      <pwg:Width>$w</pwg:Width>
      <pwg:Height>$h</pwg:Height>
    </pwg:ScanRegion>
  </pwg:ScanRegions>
  <pwg:InputSource>Platen</pwg:InputSource>
  <scan:InputSource>Platen</scan:InputSource>
  <scan:ColorMode>$mode</scan:ColorMode>
  <scan:XResolution>$dpi</scan:XResolution>
  <scan:YResolution>$dpi</scan:YResolution>
  <pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat>
  <scan:DocumentFormatExt>image/jpeg</scan:DocumentFormatExt>
</scan:ScanSettings>
"""
        }
    }
}
