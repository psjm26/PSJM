package com.parroquia.sjm.service;

import com.parroquia.sjm.model.dto.MisaComunitariaDTO;
import com.parroquia.sjm.model.dto.MisaParticularDTO;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ReporteService {

    private final WebClient supabaseWebClient;
    private static final Logger log = LoggerFactory.getLogger(ReporteService.class);
    private static final ZoneId LIMA_ZONE = ZoneId.of("America/Lima");
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public ReporteService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    record IngresoRow(
            OffsetDateTime createdAt,
            LocalDate fechaMisa,
            String recibo,
            String concepto,
            BigDecimal monto
    ) {}

    /**
     * Genera el reporte de ingresos de UN día (formato actual).
     */
    public Mono<byte[]> generarReporteIngresos(String fechaStr) {
        LocalDate selectedDate = LocalDate.parse(fechaStr);
        return consultarIngresosPorFechaMisa(selectedDate, selectedDate)
                .map(rows -> {
                    rows.sort(Comparator.comparing(IngresoRow::createdAt));
                    try {
                        return generarExcelUnDia(selectedDate, rows);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
    }

    /**
     * Genera el reporte de ingresos de TODO UN MES (bloques por día según fecha_misa).
     * Param fechaMes: "YYYY-MM"
     */
    public Mono<byte[]> generarReporteIngresosMensual(String fechaMes) {
        YearMonth ym = YearMonth.parse(fechaMes);
        LocalDate inicio = ym.atDay(1);
        LocalDate fin = ym.atEndOfMonth();

        return consultarIngresosPorFechaMisa(inicio, fin)
                .map(rows -> {
                    rows.sort(Comparator.comparing(IngresoRow::fechaMisa).thenComparing(IngresoRow::createdAt));
                    try {
                        return generarExcelMensual(ym, rows);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
    }

    /** Consulta misas particulares y comunitarias cuyo fecha_misa está en el rango [desde, hasta] */
    private Mono<List<IngresoRow>> consultarIngresosPorFechaMisa(LocalDate desde, LocalDate hasta) {
        Mono<List<MisaParticularDTO>> particularesMono = supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/misas_particulares")
                        .queryParam("fecha_misa", "gte." + desde)
                        .queryParam("fecha_misa", "lte." + hasta)
                        .build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.error("Error al consultar misas particulares para reporte: {} - {}", response.statusCode(), errorBody);
                                    return Mono.error(new RuntimeException("Error al consultar misas particulares: " + errorBody));
                                })
                )
                .bodyToFlux(MisaParticularDTO.class)
                .collectList();

        Mono<List<MisaComunitariaDTO>> comunitariasMono = supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/misas_comunitarias")
                        .queryParam("fecha_misa", "gte." + desde)
                        .queryParam("fecha_misa", "lte." + hasta)
                        .build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.error("Error al consultar misas comunitarias para reporte: {} - {}", response.statusCode(), errorBody);
                                    return Mono.error(new RuntimeException("Error al consultar misas comunitarias: " + errorBody));
                                })
                )
                .bodyToFlux(MisaComunitariaDTO.class)
                .collectList();

        return Mono.zip(particularesMono, comunitariasMono)
                .map(tuple -> {
                    List<IngresoRow> rows = new ArrayList<>();
                    for (MisaParticularDTO mp : tuple.getT1()) {
                        if (mp.fechaMisa() != null) {
                            BigDecimal ofrenda = mp.ofrenda() != null ? mp.ofrenda() : BigDecimal.ZERO;
                            String recibo = mp.numRecibo() != null ? mp.numRecibo() : "";
                            rows.add(new IngresoRow(mp.createdAt(), mp.fechaMisa(), recibo, "MISA PARTICULAR", ofrenda));
                        }
                    }
                    for (MisaComunitariaDTO mc : tuple.getT2()) {
                        if (mc.fechaMisa() != null) {
                            BigDecimal ofrenda = mc.ofrenda() != null ? mc.ofrenda() : BigDecimal.ZERO;
                            String recibo = mc.numRecibo() != null ? mc.numRecibo() : "";
                            rows.add(new IngresoRow(mc.createdAt(), mc.fechaMisa(), recibo, "MISA COMUNITARIA", ofrenda));
                        }
                    }
                    return rows;
                });
    }

    // ─────────────────────────────────────────────
    //  FORMATO UN DÍA  (Dia | Recibo | Concepto | Monto)
    // ─────────────────────────────────────────────
    byte[] generarExcelUnDia(LocalDate selectedDate, List<IngresoRow> rows) throws IOException {
        XSSFWorkbook workbook = new XSSFWorkbook();
        try {
            Sheet sheet = workbook.createSheet("Ingresos");
            sheet.setDisplayGridlines(true);

            sheet.setColumnWidth(0, 4500);
            sheet.setColumnWidth(1, 5000);
            sheet.setColumnWidth(2, 7000);
            sheet.setColumnWidth(3, 4500);

            CellStyle headerStyle = crearHeaderStyle(workbook);
            CellStyle dataStyle = crearDataStyle(workbook);
            CellStyle dateStyle = crearDateStyle(workbook);
            CellStyle reciboStyle = crearReciboStyle(workbook);
            CellStyle amountStyle = crearAmountStyle(workbook);
            CellStyle totalLabelStyle = crearTotalLabelStyle(workbook);
            CellStyle totalAmountStyle = crearTotalAmountStyle(workbook, moneyFormat(workbook));

            Row titleRow = sheet.createRow(0);
            titleRow.setHeightInPoints(24);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue("REPORTE DE INGRESOS - " + selectedDate.format(DATE_FORMATTER));
            titleCell.setCellStyle(crearTitleStyle(workbook));

            sheet.createRow(1);

            Row headerRow = sheet.createRow(2);
            headerRow.setHeightInPoints(22);
            String[] headers = {"Dia", "Recibo", "Concepto", "Monto"};
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIdx = 3;
            BigDecimal totalMonto = BigDecimal.ZERO;
            String dateFormatted = selectedDate.format(DATE_FORMATTER);

            for (IngresoRow rowData : rows) {
                Row row = sheet.createRow(rowIdx++);
                row.setHeightInPoints(20);
                row.createCell(0).setCellValue(dateFormatted);
                row.getCell(0).setCellStyle(dateStyle);
                row.createCell(1).setCellValue(rowData.recibo());
                row.getCell(1).setCellStyle(reciboStyle);
                row.createCell(2).setCellValue(rowData.concepto());
                row.getCell(2).setCellStyle(dataStyle);
                row.createCell(3).setCellValue(rowData.monto().doubleValue());
                row.getCell(3).setCellStyle(amountStyle);
                totalMonto = totalMonto.add(rowData.monto());
            }

            Row totalRow = sheet.createRow(rowIdx);
            totalRow.setHeightInPoints(22);
            totalRow.createCell(0).setCellValue("TOTAL");
            totalRow.getCell(0).setCellStyle(totalLabelStyle);
            totalRow.createCell(1).setCellValue("");
            totalRow.getCell(1).setCellStyle(totalLabelStyle);
            totalRow.createCell(2).setCellValue("");
            totalRow.getCell(2).setCellStyle(totalLabelStyle);
            totalRow.createCell(3).setCellValue(totalMonto.doubleValue());
            totalRow.getCell(3).setCellStyle(totalAmountStyle);

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            workbook.write(bos);
            return bos.toByteArray();
        } finally {
            workbook.close();
        }
    }

    // ─────────────────────────────────────────────
    //  FORMATO MENSUAL (bloques por día según fecha_misa)
    // ─────────────────────────────────────────────
    byte[] generarExcelMensual(YearMonth ym, List<IngresoRow> rows) throws IOException {
        XSSFWorkbook workbook = new XSSFWorkbook();
        try {
            Sheet sheet = workbook.createSheet("Ingresos " + ym.getMonthValue());
            sheet.setDisplayGridlines(true);

            sheet.setColumnWidth(0, 4500);
            sheet.setColumnWidth(1, 5000);
            sheet.setColumnWidth(2, 7000);
            sheet.setColumnWidth(3, 4500);

            CellStyle headerStyle = crearHeaderStyle(workbook);
            CellStyle dataStyle = crearDataStyle(workbook);
            CellStyle dateStyle = crearDateStyle(workbook);
            CellStyle reciboStyle = crearReciboStyle(workbook);
            CellStyle amountStyle = crearAmountStyle(workbook);
            CellStyle totalLabelStyle = crearTotalLabelStyle(workbook);
            CellStyle totalAmountStyle = crearTotalAmountStyle(workbook, moneyFormat(workbook));

            Row titleRow = sheet.createRow(0);
            titleRow.setHeightInPoints(24);
            Cell titleCell = titleRow.createCell(0);
            String mesNombre = ym.getMonth().getDisplayName(java.time.format.TextStyle.FULL, new java.util.Locale("es", "ES")).toUpperCase();
            titleCell.setCellValue("REPORTE DE INGRESOS MENSUAL - " + mesNombre + " " + ym.getYear());
            titleCell.setCellStyle(crearTitleStyle(workbook));

            sheet.createRow(1);

            // Agrupar por fecha_misa
            Map<LocalDate, List<IngresoRow>> porDia = rows.stream()
                    .filter(r -> r.fechaMisa() != null)
                    .collect(Collectors.groupingBy(
                            IngresoRow::fechaMisa,
                            LinkedHashMap::new,
                            Collectors.toList()));

            int rowIdx = 3;
            BigDecimal totalGlobal = BigDecimal.ZERO;

            rowIdx = escribirEncabezado(sheet, rowIdx, headerStyle);

            for (Map.Entry<LocalDate, List<IngresoRow>> entry : porDia.entrySet()) {
                LocalDate fecha = entry.getKey();
                List<IngresoRow> delDia = entry.getValue();
                String dateFormatted = fecha.format(DATE_FORMATTER);

                // Fila destacada del día
                Row diaRow = sheet.createRow(rowIdx++);
                diaRow.setHeightInPoints(18);
                Cell diaCell = diaRow.createCell(0);
                diaCell.setCellValue(dateFormatted);
                diaCell.setCellStyle(crearSubtotalStyle(workbook));

                BigDecimal totalDia = BigDecimal.ZERO;
                for (IngresoRow rowData : delDia) {
                    Row row = sheet.createRow(rowIdx++);
                    row.setHeightInPoints(20);
                    row.createCell(0).setCellValue(dateFormatted);
                    row.getCell(0).setCellStyle(dateStyle);
                    row.createCell(1).setCellValue(rowData.recibo());
                    row.getCell(1).setCellStyle(reciboStyle);
                    row.createCell(2).setCellValue(rowData.concepto());
                    row.getCell(2).setCellStyle(dataStyle);
                    row.createCell(3).setCellValue(rowData.monto().doubleValue());
                    row.getCell(3).setCellStyle(amountStyle);
                    totalDia = totalDia.add(rowData.monto());
                }

                Row subRow = sheet.createRow(rowIdx++);
                subRow.setHeightInPoints(18);
                subRow.createCell(2).setCellValue("Subtotal");
                subRow.getCell(2).setCellStyle(subtotalStyle(workbook));
                subRow.createCell(3).setCellValue(totalDia.doubleValue());
                subRow.getCell(3).setCellStyle(subtotalAmountStyle(workbook));

                totalGlobal = totalGlobal.add(totalDia);
                rowIdx++; // fila vacía
            }

            Row totalRow = sheet.createRow(rowIdx);
            totalRow.setHeightInPoints(22);
            totalRow.createCell(0).setCellValue("TOTAL GENERAL");
            totalRow.getCell(0).setCellStyle(totalLabelStyle);
            totalRow.createCell(1).setCellValue("");
            totalRow.getCell(1).setCellStyle(totalLabelStyle);
            totalRow.createCell(2).setCellValue("");
            totalRow.getCell(2).setCellStyle(totalLabelStyle);
            totalRow.createCell(3).setCellValue(totalGlobal.doubleValue());
            totalRow.getCell(3).setCellStyle(totalAmountStyle);

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            workbook.write(bos);
            return bos.toByteArray();
        } finally {
            workbook.close();
        }
    }

    private int escribirEncabezado(Sheet sheet, int rowIdx, CellStyle headerStyle) {
        Row headerRow = sheet.createRow(rowIdx++);
        headerRow.setHeightInPoints(22);
        String[] headers = {"Dia", "Recibo", "Concepto", "Monto"};
        for (int i = 0; i < headers.length; i++) {
            Cell cell = headerRow.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(headerStyle);
        }
        return rowIdx;
    }

    // ── Styles helpers ──
    private CellStyle crearTitleStyle(Workbook workbook) {
        CellStyle titleStyle = workbook.createCellStyle();
        Font titleFont = workbook.createFont();
        titleFont.setFontName("Calibri");
        titleFont.setFontHeightInPoints((short) 14);
        titleFont.setBold(true);
        titleStyle.setFont(titleFont);
        return titleStyle;
    }

    private CellStyle crearHeaderStyle(Workbook workbook) {
        Font headerFont = workbook.createFont();
        headerFont.setFontName("Calibri");
        headerFont.setFontHeightInPoints((short) 11);
        headerFont.setBold(true);
        headerFont.setColor(IndexedColors.WHITE.getIndex());

        CellStyle headerStyle = workbook.createCellStyle();
        headerStyle.setFont(headerFont);
        headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        headerStyle.setAlignment(HorizontalAlignment.CENTER);
        headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        headerStyle.setBorderTop(BorderStyle.THIN);
        headerStyle.setBorderBottom(BorderStyle.MEDIUM);
        headerStyle.setBorderLeft(BorderStyle.THIN);
        headerStyle.setBorderRight(BorderStyle.THIN);
        return headerStyle;
    }

    private CellStyle crearDataStyle(Workbook workbook) {
        Font dataFont = workbook.createFont();
        dataFont.setFontName("Calibri");
        dataFont.setFontHeightInPoints((short) 11);
        CellStyle dataStyle = workbook.createCellStyle();
        dataStyle.setFont(dataFont);
        dataStyle.setBorderTop(BorderStyle.THIN);
        dataStyle.setBorderBottom(BorderStyle.THIN);
        dataStyle.setBorderLeft(BorderStyle.THIN);
        dataStyle.setBorderRight(BorderStyle.THIN);
        dataStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        return dataStyle;
    }

    private CellStyle crearDateStyle(Workbook workbook) {
        CellStyle dateStyle = crearDataStyle(workbook);
        dateStyle.setAlignment(HorizontalAlignment.CENTER);
        return dateStyle;
    }

    private CellStyle crearReciboStyle(Workbook workbook) {
        CellStyle reciboStyle = crearDataStyle(workbook);
        reciboStyle.setAlignment(HorizontalAlignment.CENTER);
        return reciboStyle;
    }

    private short moneyFormat(Workbook workbook) {
        return workbook.createDataFormat().getFormat("#,##0.00");
    }

    private CellStyle crearAmountStyle(Workbook workbook) {
        CellStyle amountStyle = crearDataStyle(workbook);
        amountStyle.setAlignment(HorizontalAlignment.RIGHT);
        amountStyle.setDataFormat(moneyFormat(workbook));
        return amountStyle;
    }

    private CellStyle crearTotalLabelStyle(Workbook workbook) {
        Font totalFont = workbook.createFont();
        totalFont.setFontName("Calibri");
        totalFont.setFontHeightInPoints((short) 11);
        totalFont.setBold(true);
        CellStyle totalLabelStyle = workbook.createCellStyle();
        totalLabelStyle.setFont(totalFont);
        totalLabelStyle.setAlignment(HorizontalAlignment.LEFT);
        totalLabelStyle.setBorderTop(BorderStyle.THIN);
        totalLabelStyle.setBorderBottom(BorderStyle.DOUBLE);
        totalLabelStyle.setBorderLeft(BorderStyle.THIN);
        totalLabelStyle.setBorderRight(BorderStyle.THIN);
        totalLabelStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        totalLabelStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        totalLabelStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        return totalLabelStyle;
    }

    private CellStyle crearTotalAmountStyle(Workbook workbook, short moneyFormat) {
        CellStyle totalAmountStyle = crearTotalLabelStyle(workbook);
        totalAmountStyle.setAlignment(HorizontalAlignment.RIGHT);
        totalAmountStyle.setDataFormat(moneyFormat);
        return totalAmountStyle;
    }

    private CellStyle crearSubtotalStyle(Workbook workbook) {
        Font f = workbook.createFont();
        f.setFontName("Calibri");
        f.setFontHeightInPoints((short) 11);
        f.setBold(true);
        CellStyle s = workbook.createCellStyle();
        s.setFont(f);
        s.setFillForegroundColor(IndexedColors.LIGHT_BLUE.getIndex());
        s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        s.setAlignment(HorizontalAlignment.LEFT);
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        return s;
    }

    private CellStyle subtotalStyle(Workbook workbook) {
        Font f = workbook.createFont();
        f.setFontName("Calibri");
        f.setFontHeightInPoints((short) 11);
        f.setBold(true);
        CellStyle s = workbook.createCellStyle();
        s.setFont(f);
        s.setAlignment(HorizontalAlignment.RIGHT);
        return s;
    }

    private CellStyle subtotalAmountStyle(Workbook workbook) {
        CellStyle s = subtotalStyle(workbook);
        s.setDataFormat(moneyFormat(workbook));
        return s;
    }
}