package com.odeysys.common.excel;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Builds the legacy report spreadsheets: {@code .xls} (HSSF), a title row in light green bold Arial merged over the
 * table, a blank row, a cornflower-blue header row, then the data. Same layout as the legacy Excel builders.
 */
public final class LegacyXls {

    private final HSSFWorkbook workbook = new HSSFWorkbook();
    private final Sheet sheet;
    private final CellStyle titleStyle;
    private final CellStyle headerStyle;
    private CellStyle dateStyle;
    private CellStyle rowStyle;
    private int nextRow;

    public LegacyXls(String sheetName, int defaultColumnWidth) {
        sheet = workbook.createSheet(sheetName);
        sheet.setDefaultColumnWidth(defaultColumnWidth);
        titleStyle = style(IndexedColors.LIGHT_GREEN, IndexedColors.BLACK);
        headerStyle = style(IndexedColors.CORNFLOWER_BLUE, IndexedColors.BLACK);
    }

    private CellStyle style(IndexedColors fill, IndexedColors fontColor) {
        Font font = workbook.createFont();
        font.setFontName("Arial");
        font.setBold(true);
        font.setColor(fontColor.getIndex());
        CellStyle style = workbook.createCellStyle();
        style.setFont(font);
        style.setFillForegroundColor(fill.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    /** Centers the header and the data cells added from now on. */
    public LegacyXls centered() {
        headerStyle.setAlignment(HorizontalAlignment.CENTER);
        rowStyle = workbook.createCellStyle();
        rowStyle.setAlignment(HorizontalAlignment.CENTER);
        return this;
    }

    /** Title in A1, merged over {@code mergedColumns} columns, followed by one blank row. */
    public LegacyXls title(String title, int mergedColumns, int styledCells) {
        return titleAt(0, title, mergedColumns, styledCells);
    }

    /**
     * Title in cell {@code firstCell} of the first row, with {@code styledCells} styled cells from there; A1 is merged over
     * {@code mergedColumns} columns, followed by one blank row.
     */
    public LegacyXls titleAt(int firstCell, String title, int mergedColumns, int styledCells) {
        Row row = sheet.createRow(nextRow++);
        for (int i = firstCell; i < firstCell + styledCells; i++) {
            row.createCell(i).setCellStyle(titleStyle);
        }
        row.getCell(firstCell).setCellValue(title);
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, mergedColumns - 1));
        CellStyle centered = workbook.createCellStyle();
        centered.cloneStyleFrom(titleStyle);
        centered.setAlignment(HorizontalAlignment.CENTER);
        row.getCell(firstCell).setCellStyle(centered);
        sheet.createRow(nextRow++);
        return this;
    }

    /** An empty row, for the sheets that start or go on after one. */
    public LegacyXls blankRow() {
        sheet.createRow(nextRow++);
        return this;
    }

    /** Title alone in cell {@code firstColumn} of the next row, centered and merged up to {@code lastColumn}; no blank row. */
    public LegacyXls mergedTitle(int firstColumn, int lastColumn, String title) {
        Row row = sheet.createRow(nextRow++);
        Cell cell = row.createCell(firstColumn);
        cell.setCellValue(title);
        CellStyle centered = workbook.createCellStyle();
        centered.cloneStyleFrom(titleStyle);
        centered.setAlignment(HorizontalAlignment.CENTER);
        cell.setCellStyle(centered);
        sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), firstColumn, lastColumn));
        return this;
    }

    public LegacyXls header(List<String> headers) {
        return header(headers, headerStyle);
    }

    /** A header row in the title's green, as some legacy sheets have. */
    public LegacyXls greenHeader(List<String> headers) {
        return header(headers, titleStyle);
    }

    private LegacyXls header(List<String> headers, CellStyle style) {
        Row row = sheet.createRow(nextRow++);
        for (int i = 0; i < headers.size(); i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(headers.get(i));
            cell.setCellStyle(style);
        }
        return this;
    }

    /**
     * A data row: Numbers become numeric cells, times date cells shown "d/m/yy h:mm", everything else text (null =
     * empty).
     */
    public LegacyXls row(List<?> values) {
        Row row = sheet.createRow(nextRow++);
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            Cell cell = row.createCell(i);
            cell.setCellStyle(rowStyle);
            if (value instanceof Number number) {
                cell.setCellValue(number.doubleValue());
            } else if (value instanceof LocalDateTime time) {
                cell.setCellValue(time);
                cell.setCellStyle(dateStyle());
            } else if (value != null) {
                cell.setCellValue(value.toString());
            }
        }
        return this;
    }

    /** A closing row of {@code width} empty cells in title style. */
    public LegacyXls closingRow(int width) {
        Row row = sheet.createRow(nextRow++);
        for (int i = 0; i < width; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue("");
            cell.setCellStyle(titleStyle);
        }
        return this;
    }

    private CellStyle dateStyle() {
        if (dateStyle == null) {
            dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("d/m/yy h:mm"));
        }
        return dateStyle;
    }

    /** A totals row: cells 0..width-1 in title style, with label and value at the given columns. */
    public LegacyXls totals(int width, int labelColumn, String label, String value) {
        Row row = sheet.createRow(nextRow++);
        for (int i = 0; i < width; i++) {
            row.createCell(i).setCellStyle(titleStyle);
        }
        row.getCell(labelColumn).setCellValue(label);
        row.getCell(labelColumn + 1).setCellValue(value);
        return this;
    }

    /** Writes the workbook as an attachment with the legacy content type and file name. */
    public void writeTo(HttpServletResponse response, String fileName) {
        writeAs(response, "application/vnd.ms-excel", "attachment; filename=\"" + fileName + "\"");
    }

    /** Writes the workbook with a content type and disposition of the caller's choosing, for legacy's odd ones. */
    public void writeAs(HttpServletResponse response, String contentType, String contentDisposition) {
        response.setContentType(contentType);
        response.setHeader("Content-Disposition", contentDisposition);
        try (OutputStream out = response.getOutputStream(); workbook) {
            workbook.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
