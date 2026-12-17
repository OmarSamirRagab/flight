package com.odeysys.common.excel;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class SimpleXlsxTest {

    private static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                parts.put(entry.getName(), zip.readAllBytes());
            }
        }
        return parts;
    }

    private static Document xml(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    /** Each cell as reference=value, its type and style after a slash when set. */
    private static List<String> cells(Document sheet) {
        List<String> cells = new ArrayList<>();
        NodeList list = sheet.getElementsByTagNameNS("*", "c");
        for (int i = 0; i < list.getLength(); i++) {
            Element cell = (Element) list.item(i);
            String value = cell.getTextContent();
            String type = cell.getAttribute("t").isEmpty() ? "n" : cell.getAttribute("t");
            String style = cell.getAttribute("s");
            cells.add(cell.getAttribute("r") + "=" + value + "/" + type + (style.isEmpty() ? "" : "/" + style));
        }
        return cells;
    }

    @Test
    void writesAWellFormedSheetWithTitleHeaderAndRows() throws Exception {
        SimpleXlsx xlsx = new SimpleXlsx("Daily Sales Report", "Daily Sales Report", List.of("Name", "Count", "Amount"),
                List.of(20, 20, 35));
        xlsx.row(Arrays.asList("A & <b>", 3, 12.5)).row(Arrays.asList(null, null, 0.0));
        MockHttpServletResponse response = new MockHttpServletResponse();
        xlsx.writeTo(response, "Daily Sales Report.xlsx");

        assertThat(response.getContentType()).isEqualTo(SimpleXlsx.CONTENT_TYPE);
        assertThat(response.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"Daily Sales Report.xlsx\"");
        Map<String, byte[]> parts = unzip(response.getContentAsByteArray());
        assertThat(parts).containsOnlyKeys("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
                "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml");
        for (byte[] part : parts.values()) {
            xml(part); // every part parses
        }
        Document sheet = xml(parts.get("xl/worksheets/sheet1.xml"));
        assertThat(cells(sheet)).containsExactly("A1=Daily Sales Report/inlineStr/1", "A2=Name/inlineStr/2",
                "B2=Count/inlineStr/2", "C2=Amount/inlineStr/2", "A3=A & <b>/inlineStr", "B3=3/n", "C3=12.5/n",
                "A4=/inlineStr", "B4=/inlineStr", "C4=0/n");
        assertThat(((Element) sheet.getElementsByTagNameNS("*", "mergeCell").item(0)).getAttribute("ref")).isEqualTo("A1:C1");
        assertThat(((Element) sheet.getElementsByTagNameNS("*", "col").item(2)).getAttribute("width")).isEqualTo("35");
        assertThat(new String(parts.get("xl/workbook.xml"))).contains("name=\"Daily Sales Report\"");
    }

    @Test
    void namesColumnsPastZ() {
        assertThat(SimpleXlsx.column(0)).isEqualTo("A");
        assertThat(SimpleXlsx.column(25)).isEqualTo("Z");
        assertThat(SimpleXlsx.column(26)).isEqualTo("AA");
        assertThat(SimpleXlsx.column(27)).isEqualTo("AB");
        assertThat(SimpleXlsx.column(701)).isEqualTo("ZZ");
        assertThat(SimpleXlsx.column(702)).isEqualTo("AAA");
    }
}
