package com.parroquia.sjm.service;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ReporteServiceTest {

    @Test
    void testGenerarExcelCorrectly() throws Exception {
        // Mock WebClient (not strictly used by generarExcel, but needed for constructor)
        WebClient webClient = mock(WebClient.class);
        ReporteService service = new ReporteService(webClient);

        LocalDate date = LocalDate.of(2026, 8, 9);
        List<ReporteService.IngresoRow> rows = Arrays.asList(
                new ReporteService.IngresoRow(
                        OffsetDateTime.of(2026, 8, 9, 8, 0, 0, 0, ZoneOffset.ofHours(-5)),
                        date,
                        "R-001",
                        "MISA PARTICULAR",
                        new BigDecimal("50.00")
                ),
                new ReporteService.IngresoRow(
                        OffsetDateTime.of(2026, 8, 9, 10, 30, 0, 0, ZoneOffset.ofHours(-5)),
                        date,
                        "R-002",
                        "MISA COMUNITARIA",
                        new BigDecimal("20.00")
                )
        );

        byte[] result = service.generarExcelUnDia(date, rows);
        assertNotNull(result);
        assertTrue(result.length > 0);

        // Verify content by loading it into POI
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(result))) {
            Sheet sheet = workbook.getSheet("Ingresos");
            assertNotNull(sheet);

            // Title row
            Row titleRow = sheet.getRow(0);
            assertNotNull(titleRow);
            assertEquals("REPORTE DE INGRESOS - 09/08/2026", titleRow.getCell(0).getStringCellValue());

            // Header row
            Row headerRow = sheet.getRow(2);
            assertNotNull(headerRow);
            assertEquals("Dia", headerRow.getCell(0).getStringCellValue());
            assertEquals("Recibo", headerRow.getCell(1).getStringCellValue());
            assertEquals("Concepto", headerRow.getCell(2).getStringCellValue());
            assertEquals("Monto", headerRow.getCell(3).getStringCellValue());

            // First data row
            Row dataRow1 = sheet.getRow(3);
            assertNotNull(dataRow1);
            assertEquals("09/08/2026", dataRow1.getCell(0).getStringCellValue());
            assertEquals("R-001", dataRow1.getCell(1).getStringCellValue());
            assertEquals("MISA PARTICULAR", dataRow1.getCell(2).getStringCellValue());
            assertEquals(50.00, dataRow1.getCell(3).getNumericCellValue());

            // Second data row
            Row dataRow2 = sheet.getRow(4);
            assertNotNull(dataRow2);
            assertEquals("09/08/2026", dataRow2.getCell(0).getStringCellValue());
            assertEquals("R-002", dataRow2.getCell(1).getStringCellValue());
            assertEquals("MISA COMUNITARIA", dataRow2.getCell(2).getStringCellValue());
            assertEquals(20.00, dataRow2.getCell(3).getNumericCellValue());

            // Total row
            Row totalRow = sheet.getRow(5);
            assertNotNull(totalRow);
            assertEquals("TOTAL", totalRow.getCell(0).getStringCellValue());
            assertEquals("", totalRow.getCell(1).getStringCellValue());
            assertEquals("", totalRow.getCell(2).getStringCellValue());
            assertEquals(70.00, totalRow.getCell(3).getNumericCellValue());
        }
    }
}
