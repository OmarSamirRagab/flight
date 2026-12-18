package com.odeysys.admin.report;

import com.odeysys.common.excel.LegacyXls;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/** Reads a written spreadsheet back, for the tests of the downloads. */
public final class ReportSheets {

    private ReportSheets() {
    }

    public static HSSFWorkbook workbook(LegacyXls xls) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        xls.writeTo(response, "x.xls");
        return new HSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    public static List<String> cells(Row row) {
        List<String> values = new ArrayList<>();
        row.forEach(cell -> values.add(switch (cell.getCellType()) {
            case NUMERIC -> String.valueOf(cell.getNumericCellValue());
            default -> cell.getStringCellValue();
        }));
        return values;
    }
}
