package com.odeysys.common.excel;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A one-sheet .xlsx written by hand (Office Open XML, SpreadsheetML): a merged green title row, a blue header row and data
 * rows, as legacy's {@code ExcelReportGenerator} made them with POI, without the poi-ooxml library. Numbers become
 * numeric cells, anything else inline text, null an empty text.
 */
public class SimpleXlsx {

    public static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final int TITLE_STYLE = 1;
    private static final int HEADER_STYLE = 2;

    private final String sheetName;
    private final String title;
    private final List<String> headers;
    private final List<Integer> widths;
    private final List<List<?>> rows = new ArrayList<>();

    /** {@code widths} in characters, one per header. */
    public SimpleXlsx(String sheetName, String title, List<String> headers, List<Integer> widths) {
        if (headers.size() != widths.size()) {
            throw new IllegalArgumentException("one width per header");
        }
        this.sheetName = sheetName;
        this.title = title;
        this.headers = List.copyOf(headers);
        this.widths = List.copyOf(widths);
    }

    public SimpleXlsx row(List<?> values) {
        rows.add(values);
        return this;
    }

    /** Writes the workbook as an attachment named {@code fileName}. */
    public void writeTo(HttpServletResponse response, String fileName) {
        response.setContentType(CONTENT_TYPE);
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        try (OutputStream out = response.getOutputStream()) {
            write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void write(OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        entry(zip, "[Content_Types].xml", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
                <Default Extension="xml" ContentType="application/xml"/>\
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>\
                <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>\
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>\
                </Types>""");
        entry(zip, "_rels/.rels", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>\
                </Relationships>""");
        entry(zip, "xl/workbook.xml", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" \
                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">\
                <sheets><sheet name="%s" sheetId="1" r:id="rId1"/></sheets></workbook>""".formatted(escape(sheetName)));
        entry(zip, "xl/_rels/workbook.xml.rels", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>\
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>\
                </Relationships>""");
        entry(zip, "xl/styles.xml", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">\
                <fonts count="2"><font><sz val="11"/><name val="Calibri"/></font>\
                <font><b/><sz val="10"/><color rgb="FF000000"/><name val="Arial"/></font></fonts>\
                <fills count="4"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>\
                <fill><patternFill patternType="solid"><fgColor rgb="FFCCFFCC"/></patternFill></fill>\
                <fill><patternFill patternType="solid"><fgColor rgb="FF9999FF"/></patternFill></fill></fills>\
                <borders count="1"><border/></borders>\
                <cellStyleXfs count="1"><xf/></cellStyleXfs>\
                <cellXfs count="3"><xf/>\
                <xf fontId="1" fillId="2" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>\
                <xf fontId="1" fillId="3" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>\
                </cellXfs></styleSheet>""");
        entry(zip, "xl/worksheets/sheet1.xml", sheet());
        zip.finish();
    }

    private String sheet() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""");
        for (int i = 0; i < widths.size(); i++) {
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1).append("\" width=\"")
                    .append(widths.get(i)).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData>");
        xml.append("<row r=\"1\">");
        text(xml, "A1", title, TITLE_STYLE);
        xml.append("</row><row r=\"2\">");
        for (int i = 0; i < headers.size(); i++) {
            text(xml, column(i) + 2, headers.get(i), HEADER_STYLE);
        }
        xml.append("</row>");
        for (int r = 0; r < rows.size(); r++) {
            int number = r + 3;
            xml.append("<row r=\"").append(number).append("\">");
            List<?> values = rows.get(r);
            for (int i = 0; i < values.size(); i++) {
                String ref = column(i) + number;
                if (values.get(i) instanceof Number value) {
                    xml.append("<c r=\"").append(ref).append("\"><v>").append(numeric(value)).append("</v></c>");
                } else {
                    text(xml, ref, values.get(i) == null ? "" : values.get(i).toString(), 0);
                }
            }
            xml.append("</row>");
        }
        xml.append("</sheetData><mergeCells count=\"1\"><mergeCell ref=\"A1:").append(column(headers.size() - 1))
                .append("1\"/></mergeCells></worksheet>");
        return xml.toString();
    }

    private static void text(StringBuilder xml, String ref, String value, int style) {
        xml.append("<c r=\"").append(ref).append('"');
        if (style != 0) {
            xml.append(" s=\"").append(style).append('"');
        }
        xml.append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(value)).append("</t></is></c>");
    }

    private static String numeric(Number value) {
        double number = value.doubleValue();
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            return "0";
        }
        return number == Math.rint(number) && Math.abs(number) < 1e15 ? Long.toString((long) number) : Double.toString(number);
    }

    /** A, B, ... Z, AA, AB, ... */
    static String column(int index) {
        StringBuilder name = new StringBuilder();
        for (int i = index + 1; i > 0; i = (i - 1) / 26) {
            name.insert(0, (char) ('A' + (i - 1) % 26));
        }
        return name.toString();
    }

    /** XML text, without the control characters XML 1.0 does not allow. */
    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> {
                    if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
