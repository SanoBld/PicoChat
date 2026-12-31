package com.picochat.app.domain

import com.picochat.app.util.Zip

/** PowerPoint presentations, in 16:9, with a plain theme. */
internal object SlideWriter {
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val P = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val NS = "xmlns:a=\"$A\" xmlns:r=\"$OFFICE\" xmlns:p=\"$P\""
    private const val GROUP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"

    private fun runs(line: String, size: Int, color: String, bold: Boolean = false): String = FileConvert.pieces(line).joinToString("") { p ->
        val attributes = buildString {
            append("lang=\"en-US\" sz=\"$size\"")
            if (p.bold || bold) append(" b=\"1\"")
            if (p.italic) append(" i=\"1\"")
            if (p.underline) append(" u=\"sng\"")
            if (p.strike) append(" strike=\"sngStrike\"")
        }
        // The order of the children is fixed by the format: colour, highlight, font.
        val highlight = if (p.mark) "<a:highlight><a:srgbClr val=\"FFF200\"/></a:highlight>" else ""
        val font = if (p.code) "<a:latin typeface=\"Courier New\"/>" else ""
        "<a:r><a:rPr $attributes><a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill>$highlight$font</a:rPr><a:t>${FileConvert.escape(p.text)}</a:t></a:r>"
    }

    private fun box(id: Int, x: Int, y: Int, width: Int, height: Int, paragraphs: String, anchor: String = "t") =
        "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Text $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/>" +
            "<a:ext cx=\"$width\" cy=\"$height\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr><p:txBody>" +
            "<a:bodyPr wrap=\"square\" anchor=\"$anchor\"><a:normAutofit/></a:bodyPr><a:lstStyle/>$paragraphs</p:txBody></p:sp>"

    private fun slide(slide: Slide, first: Boolean): String {
        // A first slide with only a title is the cover.
        val cover = first && slide.lines.size <= 1
        val title = "<a:p>${if (cover) "<a:pPr algn=\"ctr\"/>" else ""}${runs(slide.title, if (cover) 4400 else 3200, "1F3864", bold = true)}</a:p>"
        val body = slide.lines.joinToString("") { line ->
            val margin = 342900 * (line.depth + 1)
            val properties = if (line.bullet && !cover) {
                "<a:pPr marL=\"$margin\" indent=\"-342900\"><a:spcBef><a:spcPts val=\"600\"/></a:spcBef><a:buChar char=\"•\"/></a:pPr>"
            } else {
                "<a:pPr ${if (cover) "algn=\"ctr\"" else "marL=\"0\" indent=\"0\""}><a:spcBef><a:spcPts val=\"600\"/></a:spcBef><a:buNone/></a:pPr>"
            }
            "<a:p>$properties${runs(line.text, 2000 - 200 * line.depth.coerceAtMost(3), "262626")}</a:p>"
        }
        val boxes = if (cover) {
            box(2, 838200, 1600000, 10515600, 2000000, title, "b") + if (body.isEmpty()) "" else box(3, 838200, 3800000, 10515600, 1500000, body)
        } else {
            box(2, 838200, 365125, 10515600, 1100000, title, "b") + if (body.isEmpty()) "" else box(3, 838200, 1700000, 10515600, 4600000, body)
        }
        return "$XML<p:sld $NS><p:cSld><p:spTree>$GROUP$boxes</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
    }

    private fun theme(): String {
        val colors = listOf(
            "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "1F3864", "lt2" to "EEECE1", "accent1" to "4472C4", "accent2" to "ED7D31",
            "accent3" to "A5A5A5", "accent4" to "FFC000", "accent5" to "5B9BD5", "accent6" to "70AD47", "hlink" to "0563C1", "folHlink" to "954F72",
        ).joinToString("") { (name, value) -> "<a:$name><a:srgbClr val=\"$value\"/></a:$name>" }
        val font = "<a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/>"
        val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
        val line = "<a:ln w=\"9525\">$fill</a:ln>"
        val effect = "<a:effectStyle><a:effectLst/></a:effectStyle>"
        return "$XML<a:theme xmlns:a=\"$A\" name=\"Pico\"><a:themeElements><a:clrScheme name=\"Pico\">$colors</a:clrScheme>" +
            "<a:fontScheme name=\"Pico\"><a:majorFont>$font</a:majorFont><a:minorFont>$font</a:minorFont></a:fontScheme>" +
            "<a:fmtScheme name=\"Pico\"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${line.repeat(3)}</a:lnStyleLst>" +
            "<a:effectStyleLst>${effect.repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme>" +
            "</a:themeElements></a:theme>"
    }

    fun pptx(slides: List<Slide>): ByteArray {
        val presentation = "$XML<p:presentation $NS><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>" +
            slides.indices.joinToString("") { "<p:sldId id=\"${256 + it}\" r:id=\"rId${it + 3}\"/>" } +
            "</p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>"
        val map = "bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" " +
            "accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\""
        val files = linkedMapOf(
            "[Content_Types].xml" to contentTypes(
                "/ppt/presentation.xml" to "presentationml.presentation.main",
                "/ppt/slideMasters/slideMaster1.xml" to "presentationml.slideMaster",
                "/ppt/slideLayouts/slideLayout1.xml" to "presentationml.slideLayout",
                "/ppt/theme/theme1.xml" to "theme",
                *slides.indices.map { "/ppt/slides/slide${it + 1}.xml" to "presentationml.slide" }.toTypedArray(),
            ),
            "_rels/.rels" to relationships("officeDocument" to "ppt/presentation.xml"),
            "ppt/presentation.xml" to presentation,
            "ppt/_rels/presentation.xml.rels" to relationships(
                "slideMaster" to "slideMasters/slideMaster1.xml", "theme" to "theme/theme1.xml",
                *slides.indices.map { "slide" to "slides/slide${it + 1}.xml" }.toTypedArray(),
            ),
            "ppt/theme/theme1.xml" to theme(),
            "ppt/slideMasters/slideMaster1.xml" to "$XML<p:sldMaster $NS><p:cSld><p:spTree>$GROUP</p:spTree></p:cSld><p:clrMap $map/>" +
                "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>",
            "ppt/slideMasters/_rels/slideMaster1.xml.rels" to relationships(
                "slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml",
            ),
            "ppt/slideLayouts/slideLayout1.xml" to "$XML<p:sldLayout $NS type=\"blank\"><p:cSld name=\"Blank\"><p:spTree>$GROUP</p:spTree></p:cSld>" +
                "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>",
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to relationships("slideMaster" to "../slideMasters/slideMaster1.xml"),
        )
        slides.forEachIndexed { i, s ->
            files["ppt/slides/slide${i + 1}.xml"] = slide(s, i == 0)
            files["ppt/slides/_rels/slide${i + 1}.xml.rels"] = relationships("slideLayout" to "../slideLayouts/slideLayout1.xml")
        }
        return Zip.build(files)
    }
}
