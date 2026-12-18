# 🔌 Referencia de API REST — SJM Backend

Base URL local por defecto: `http://localhost:8081/api/v1/psjm`  
Base URL producción (Render): `https://<tu-servicio>.onrender.com/api/v1/psjm`

> **Autenticación:** Excepto los 5 endpoints públicos, todas las rutas requieren el header `Authorization: Bearer <token>` emitido en `/usuarios/login` o `/usuarios/registrar`.  
> **Cargos permitidos:** `ROLE_PARROCO`, `ROLE_ADMINISTRADOR_PARROQUIAL`, `ROLE_ADMINISTRADOR`, `ROLE_VICARIO`, `ROLE_SACRISTAN`, `ROLE_SECRETARIA`.

---

## 1. Endpoints Públicos y Usuarios

| Método | Ruta | Parámetros / Body | Descripción / Acceso |
|---|---|---|---|
| `GET` | `/health` | — | Healthcheck (`"OK"`). Público. |
| `POST` | `/usuarios/login` | JSON `{"usuario": "...", "clave": "..."}` | Autentica con BCrypt y devuelve datos de usuario + JWT. Público. |
| `POST` | `/usuarios/registrar` | JSON `UsuarioDTO` (`usuario`, `clave` ≥6 chars, `nombres`, `apellidos`, `cargo`, `correo`, `telefono`) | Registra usuario (`201 Created`) y devuelve JWT. Público. |
| `POST` | `/usuarios/solicitar-recuperacion` | JSON `{"identificador": "usuario o correo"}` | Envía código OTP de 8 dígitos vía Brevo (vigencia 10 min). Público. |
| `POST` | `/usuarios/restablecer-clave` | JSON `{"identificador": "...", "codigo": "12345678", "nuevaClave": "..."}` | Valida código OTP y actualiza clave con BCrypt. Público. |
| `GET` | `/usuarios/sacerdotes` | — | Lista sacerdotes activos (`parroco`, `administrador parroquial`, `vicario`). **Solo `ROLE_SECRETARIA`**. |

> **Cargos válidos al registrar:** `"Párroco"`, `"Administrador Parroquial"`, `"Administrador"`, `"Vicario"`, `"Sacristán"`, `"Secretaria"`.

---

## 2. Agenda y Horarios (`horario`)

| Método | Ruta | Parámetros / Body | Descripción |
|---|---|---|---|
| `GET` | `/consultar/horario` | Query: `fechaInicio`, `fechaFin` (`YYYY-MM-DD`) | Horarios agrupados por día (`HorarioMisas`). |
| `POST` | `/guardar/evento` | JSON evento (`fecha`, `hora`, `tipo_evento`, `celebrante`, `detalles`, `idMisa`) | Crea evento en agenda (`201 Created`). |
| `PATCH` | `/actualizar/evento` | Query: `id`; Body: JSON campos | Actualiza evento por `id`. |
| `PATCH` | `/actualizar/horario/idmisa` | Query: `idMisa`; Body: JSON campos | Actualiza evento por `idMisa`. |
| `DELETE` | `/eliminar/evento` | Query: `id` | Elimina evento por `id`. |

---

## 3. Misas Particulares y Comunitarias

| Método | Ruta | Parámetros / Body | Descripción |
|---|---|---|---|
| `POST` | `/guardar/misaparticular` | Body: `{"misa": { ... }}` | Registra una misa particular. |
| `POST` | `/guardar/misacomunitaria` | Body: `{"misa": { ... }}` o `{"misa": [ ... ]}` | Registra una o varias misas comunitarias. |
| `POST` | `/agregar/intencion` | Query: `tipoIntencion` (`Particular` \| `Comunitaria`); Body: JSON intención | Agrega intención (`201 Created`). |
| `GET` | `/consultar/misa-disponible` | Query: `fecha`, `hora` | Verifica disponibilidad cruzando particulares y comunitarias. |
| `GET` | `/consultar/misas` | Query: `fechaInicio`, `fechaFin` | Devuelve `{"particular": [...], "comunitaria": [...]}`. |
| `GET` | `/consultar/recibo` | Query: `numRecibo` | Busca un recibo en particulares y comunitarias. |
| `PATCH` | `/actualizar/misaparticular` | Query: `idMisa`; Body: JSON cambios | Actualiza misa particular por `idMisa`. |
| `PATCH` | `/actualizar/misacomunitaria` | Query: `idMisa`; Body: JSON cambios | Actualiza misa comunitaria por `idMisa`. |
| `PATCH` | `/actualizar/recibo` | Query: `id`; Body: JSON cambios | Actualiza un recibo comunitario por `id`. |
| `DELETE` | `/eliminar/recibo` | Query: `idMisa`, `numRecibo` | Elimina recibo comunitario. |
| `DELETE` | `/eliminar/misa` | Query: `idMisa`, `tipo` (default `particular`; usar `comunitaria` si aplica) | Elimina el evento en `horario` y la misa correspondiente. |

---

## 4. Consultas Genéricas y Sacramentos

| Método | Ruta | Parámetros / Body | Descripción |
|---|---|---|---|
| `GET` | `/consultar/tabla` | Query: `tabla`, `limit`, `offset`, `order` y filtros dinámicos | Consulta cualquier tabla en Supabase (auto-aplica `eq.` o `ilike.` si contiene `%`). |
| `GET` | `/consultar/tabla/count` | Query: `tabla` y filtros dinámicos | Devuelve conteo exacto de filas. |
| `POST` | `/guardar/bautizo` | Body: `BautizosDTO` | Registra un bautizo (`201 Created`). |
| `POST` | `/guardar/sacramento` | Query: `tabla` (`bautizos`, `confirmaciones`, `matrimonios`); Body: JSON | Inserta registro sacramental. |
| `PATCH` | `/actualizar/sacramento` | Query: `tabla`, `id`; Body: JSON | Actualiza registro sacramental por `id`. |
| `DELETE` | `/eliminar/sacramento` | Query: `tabla`, `id` | Elimina registro sacramental por `id`. |

---

## 5. Proclamas Matrimoniales y Avisos Parroquiales

| Método | Ruta | Parámetros / Body | Descripción |
|---|---|---|---|
| `GET` | `/proclamas` | Query: `desde`, `hasta` (`YYYY-MM-DD`) | Consulta proclamas vigentes en el rango. |
| `POST` | `/proclamas` | Body: JSON (`nombres_novio`, `nombres_novia`, `fecha_desde`, `fecha_hasta`, etc.) | Crea proclama (`201 Created`). |
| `PATCH` | `/proclamas/{id}` | Path: `id`; Body: JSON | Actualiza proclama (`archived_local_only: true` si no hay filas). |
| `DELETE` | `/proclamas/{id}` | Path: `id` | Elimina proclama (`204 No Content`). |
| `GET` | `/avisos` | Query: `desde`, `hasta` (`YYYY-MM-DD`) | Consulta avisos en el rango. |
| `POST` | `/avisos` | Body: JSON (`fecha_aviso`, `descripcion`, etc.) | Crea aviso (`201 Created`). |
| `PATCH` | `/avisos/{id}` | Path: `id`; Body: JSON | Actualiza aviso. |
| `DELETE` | `/avisos/{id}` | Path: `id` | Elimina aviso (`204 No Content`). |

---

## 6. Exportación de Documentos, Reportes, Manuales e Instaladores

| Método | Ruta | Parámetros | Respuesta |
|---|---|---|---|
| `GET` | `/exportar/constancia/bautizo` | Query: `id` | Archivo `.docx` (desde `maqueta_constancia_bautizo.docx`). |
| `GET` | `/exportar/constancia/confirmacion` | Query: `id` | Archivo `.docx` (desde `maqueta_constancia_confirmacion.docx`). |
| `GET` | `/exportar/misaparticular` | Query: `fecha` | Hoja de misas particulares del día en `.docx`. |
| `GET` | `/exportar/misacomunitaria` | Query: `fecha`, `hora` | Hoja de misa comunitaria agrupada por intención en `.docx`. |
| `GET` | `/reporte/ingresos` | Query: `fecha` | Reporte diario de ingresos en Excel `.xlsx`. |
| `GET` | `/reporte/ingresos/mensual` | Query: `mes` (`YYYY-MM`) | Reporte mensual de ingresos con subtotales diarios en `.xlsx`. |
| `GET` | `/consultar/documento` | Query: `nombre` | Manual `.docx` inline (`guia-instalacion-windows`, `guia-instalacion-android`, `guia-instalacion-ios`, `manual-agenda`, `manual-misas`, `manual-bautizo`, `manual-confirmacion`, `manual-matrimonio`). |
| `GET` | `/descargar/instalador` | Query: `nombre` | Descarga `.rar` (`instalador-windows-parte1`..`5`, `instalador-android`, `instalador-ios`). |

---

## 7. Modelos DTO Principales (JSON `snake_case`)

- **`BautizosDTO` (`bautizos`):** `id`, `apellidos`, `nombres`, `libro`, `folio`, `n_de_registro`, `anio_b`, `dia_b`, `mes_b`, `ministro`, `lugar_nacimiento`, `dia_n`, `mes_n`, `anio_n`, `nombre_y_apellido_padre`, `lugar_nacimiento_p`, `nombre_y_apellido_madre`, `lugar_nacimiento_m`, `nombre_padrino`, `nombre_madrina`, `anotaciones`, `estado`, `created_at`, `updated_at`.
- **`MisaParticularDTO` (`misas_particulares`):** `id`, `fecha_misa`, `hora_misa`, `intencion`, `ofrece`, `ofrenda`, `numRecibo`, `pagado`, `anotaciones`, `celebrante`, `idMisa`, `tipoMisa`, `created_at`, `updated_at`.
- **`MisaComunitariaDTO` (`misas_comunitarias`):** `id`, `fecha_misa`, `hora_misa`, `intencionSalud`, `intencionAccionGracias`, `intencionDifuntos`, `ofrenda`, `numRecibo`, `pagado`, `anotaciones`, `celebrante`, `idMisa`, `created_at`, `updated_at`.
- **`HorarioDTO` (`horario`):** `id`, `fecha`, `hora`, `tipo_evento`, `celebrante`, `detalles`, `idMisa`, `created_at`, `updated_at`.
- **`UsuarioDTO` (`usuarios`):** `id`, `usuario`, `clave`, `nombres`, `apellidos`, `cargo`, `telefono`, `correo`, `activo`, `created_at`, `updated_at`.

---

## 8. Manejo Global de Errores (`GlobalExceptionHandler`)

Las excepciones devuelven JSON con la estructura:
```json
{
  "timestamp": "2026-12-17T18:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Descripción legible del error",
  "path": ""
}
```
- `400 Bad Request`: validaciones de negocio (`IllegalArgumentException` o parámetros inválidos).
- `401 Unauthorized`: token JWT ausente, inválido o expirado.
- `403 Forbidden`: cargo sin permiso para el endpoint (ej. `/usuarios/sacerdotes` sin `ROLE_SECRETARIA`).
- `507 Insufficient Storage`: Supabase alcanzó el límite de 500 MB (`message: "SUPABASE_STORAGE_FULL"`).
- `503 Service Unavailable`: fallo al enviar correo vía Brevo en recuperación de clave.
- `500 Internal Server Error`: error interno no controlado.
