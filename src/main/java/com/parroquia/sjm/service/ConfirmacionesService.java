package com.parroquia.sjm.service;

import org.apache.logging.log4j.util.Strings;
import org.apache.poi.xwpf.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Servicio de Confirmaciones.
 * Genera la constancia (Word) a partir de la plantilla
 * templates/maqueta_constancia_confirmacion.docx (patrón igual que BautizosService).
 */
@Service
public class ConfirmacionesService {

    private final WebClient supabaseWebClient;
    private static final Logger log = LoggerFactory.getLogger(ConfirmacionesService.class);

    public record ConfirmacionReporte(byte[] contenido, String nombrePersona) {}

    public ConfirmacionesService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    public Mono<ConfirmacionReporte> exportarCertificadoConfirmacion(Long id) {
        return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/confirmaciones").queryParam("id", "eq." + id).build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.error("Error de Supabase al consultar confirmacion {}: {}", id, errorBody);
                                    return Mono.error(new RuntimeException("Error al consultar confirmación en Supabase"));
                                })
                )
                .bodyToFlux(Map.class)
                .collectList()
                .flatMap(list -> {
                    if (list.isEmpty()) return Mono.error(new RuntimeException("Confirmación no encontrada"));
                    Map<String, Object> data = new LinkedHashMap<>((Map<String, Object>) list.get(0));
                    return procesarMaquetaWord(data)
                            .map(bytes -> new ConfirmacionReporte(bytes, nvl(get(data, "nombres"))));
                });
    }

    private Mono<byte[]> procesarMaquetaWord(Map<String, Object> data) {
        return Mono.fromCallable(() -> {
            ClassPathResource res = new ClassPathResource("templates/maqueta_constancia_confirmacion.docx");
            LocalDate hoy = LocalDate.now();

            try (InputStream is = res.getInputStream();
                 XWPFDocument doc = new XWPFDocument(is);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {

                Map<String, String> replacements = new HashMap<>();
                replacements.put("{{APELLIDOS}}", nvl(get(data, "apellidos")).toUpperCase());
                replacements.put("{{NOMBRES}}", nvl(get(data, "nombres")).toUpperCase());
                replacements.put("{{LIBRO}}", toRoman(nvl(get(data, "libro"))).toUpperCase());
                replacements.put("{{FOL}}", nvl(get(data, "folio")));
                replacements.put("{{REG}}", nvl(get(data, "n_de_registro")));

                // Fecha de Confirmación (la maqueta usa sufijo _B genérico)
                replacements.put("{{DIA_B}}", nvl(get(data, "dia_c")));
                replacements.put("{{MES_B}}", nvl(get(data, "mes_c")).toUpperCase());
                replacements.put("{{ANIO_B}}", nvl(get(data, "anio_c")));

                replacements.put("{{DIA_N}}", "");
                replacements.put("{{MES_N}}", "");
                replacements.put("{{ANIO_N}}", "");

                replacements.put("{{LUGAR_N}}", nvl(get(data, "lugar_confirmacion")).toUpperCase());
                replacements.put("{{PADRE}}", nvl(get(data, "nombre_y_apellido_padre")).toUpperCase());
                replacements.put("{{MADRE}}", nvl(get(data, "nombre_y_apellido_madre")).toUpperCase());
                replacements.put("{{PADRINO}}", nvl(get(data, "nombre_y_apellido_pad")).toUpperCase());
                replacements.put("{{MADRINA}}", "");
                replacements.put("{{ANOTACIONES}}", Strings.isEmpty(nvl(get(data, "estado")))
                        ? "NINGUNA" : nvl(get(data, "estado")).toUpperCase());

                replacements.put("{{D}}", String.format("%02d", hoy.getDayOfMonth()));
                replacements.put("{{MES}}", hoy.getMonth().getDisplayName(TextStyle.FULL, new Locale("es", "ES")).toUpperCase());
                replacements.put("{{A}}", String.valueOf(hoy.getYear()));

                doc.getParagraphs().forEach(p -> replacePlaceholdersInParagraph(p, replacements));
                for (XWPFTable tbl : doc.getTables()) {
                    for (XWPFTableRow row : tbl.getRows()) {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            cell.getParagraphs().forEach(p -> replacePlaceholdersInParagraph(p, replacements));
                        }
                    }
                }

                doc.write(out);
                return out.toByteArray();
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private String get(Map<String, Object> data, String key) {
        Object v = data.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    private String nvl(String val) { return val == null ? "" : val; }

    private String toRoman(String input) {
        try {
            int number = Integer.parseInt(input);
            if (number < 1 || number > 3999) return input;
            TreeMap<Integer, String> map = new TreeMap<>();
            map.put(1000, "M"); map.put(900, "CM"); map.put(500, "D"); map.put(400, "CD");
            map.put(100, "C"); map.put(90, "XC"); map.put(50, "L"); map.put(40, "XL");
            map.put(10, "X"); map.put(9, "IX"); map.put(5, "V"); map.put(4, "IV"); map.put(1, "I");
            StringBuilder sb = new StringBuilder();
            while (number > 0) {
                int l = map.floorKey(number);
                sb.append(map.get(l));
                number -= l;
            }
            return sb.toString();
        } catch (NumberFormatException e) {
            return input;
        }
    }

    private void replacePlaceholdersInParagraph(XWPFParagraph p, Map<String, String> replacements) {
        for (XWPFRun r : p.getRuns()) {
            String text = r.getText(0);
            if (text != null) {
                for (Map.Entry<String, String> entry : replacements.entrySet()) {
                    if (text.contains(entry.getKey())) {
                        text = text.replace(entry.getKey(), entry.getValue());
                        r.setText(text, 0);
                    }
                }
            }
        }
    }
}