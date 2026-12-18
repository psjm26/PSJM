# 🏛️ SJM Backend — Sistema de Gestión Parroquial (Parroquia San Juan Macías)

Backend REST reactivo en Java / Spring Boot WebFlux para el **Sistema de Gestión Parroquial**, desplegado en **Render**, conectado por HTTP a **Supabase** (PostgreSQL REST API) y con envío de correos transaccionales vía **Brevo**.

> **Documentación de endpoints:** Consulta [ENDPOINTS_REFERENCE.md](./ENDPOINTS_REFERENCE.md) para ver el catálogo completo de los 44 endpoints (`/api/v1/psjm`), roles, payloads JSON y códigos de error.

---

## 📦 Módulos y Funcionalidades Actuales

1. **Autenticación, Roles y Recuperación de Clave (`UsuarioService`, `TokenService`, `PasswordResetService`, `WebSecurityConfig`)**
   - Registro y login con contraseñas encriptadas con **BCrypt**.
   - Emisión y validación de tokens **JWT (HS256)** con vigencia de **186 días** y caché en memoria.
   - Control de acceso por cargo (`ROLE_PARROCO`, `ROLE_ADMINISTRADOR_PARROQUIAL`, `ROLE_ADMINISTRADOR`, `ROLE_VICARIO`, `ROLE_SACRISTAN`, `ROLE_SECRETARIA`).
   - Consulta de sacerdotes activos (`GET /api/v1/psjm/usuarios/sacerdotes`, exclusivo para `ROLE_SECRETARIA`).
   - Recuperación de contraseña mediante código OTP numérico de **8 dígitos** (vigencia de 10 minutos, máximo 5 intentos fallidos, cooldown de 60 segundos entre solicitudes), enviado por correo HTML con emblema y marca de agua vía **Brevo**.

2. **Agenda y Horarios Parroquiales (`HorarioService`)**
   - Consulta de eventos agrupados por día y ordenados cronológicamente (`horario`).
   - Creación, actualización (por `id` o `idMisa`) y eliminación de eventos en la agenda.

3. **Gestión de Misas Particulares y Comunitarias (`MisaParticularService`, `MisaComunitariaService`)**
   - Registro individual o en lote, edición, consulta de disponibilidad por fecha/hora y listado por rango de fechas (`misas_particulares`, `misas_comunitarias`).
   - Gestión de recibos comunitarios (`actualizar/recibo`, `eliminar/recibo`, `consultar/recibo`).
   - Exportación de hojas de misas en formato **Word (`.docx`)** generadas con Apache POI.

4. **Sacramentos y Constancias (`BautizosService`, `ConfirmacionesService`, `SacramentoService`)**
   - Registro especializado de bautizos (`bautizos`) y CRUD genérico para tablas sacramentales (`bautizos`, `confirmaciones`, `matrimonios`), con detección de almacenamiento lleno en Supabase (`SUPABASE_STORAGE_FULL` / HTTP `507`).
   - Generación de **constancias en Word (`.docx`)** a partir de maquetas en `src/main/resources/templates/` (`maqueta_constancia_bautizo.docx`, `maqueta_constancia_confirmacion.docx`; también existe `maqueta_constancia_matrimonio.docx`), convirtiendo el número de libro a números romanos y completando los marcadores `{{...}}`.

5. **Consultas Genéricas (`ConsultaService`)**
   - Consultas dinámicas (`GET /consultar/tabla`) y conteo exacto (`GET /consultar/tabla/count`) sobre tablas de Supabase con filtros (`eq.`, `ilike.`, `gte.`, `lte.`, etc.), paginación y ordenamiento.

6. **Publicaciones Parroquiales (`PublicacionesParroquialesService`)**
   - Gestión completa (consultar, crear, actualizar, eliminar) de **Proclamas Matrimoniales** (`proclamas_matrimoniales`) y **Avisos Parroquiales** (`avisos_parroquiales`) por rango de fechas.

7. **Reportes Financieros en Excel (`ReporteService`)**
   - Generación de reportes de ingresos en **Excel (`.xlsx`)** diarios y mensuales combinando misas particulares y comunitarias, con subtotales por día y total general.

8. **Manuales e Instaladores (`DocumentoService`)**
   - Descarga desde el backend de manuales de usuario en `.docx` (`templates/manuales/`) e instaladores empaquetados en `.rar` para Windows (5 partes), Android e iOS (`templates/instaladores/`).

9. **Mantenimiento Automático y Keep-Alive (`KeepAliveService`, `DataCleanupService`)**
   - `@EnableScheduling` ejecuta un ping cada **150 segundos** (`fixedRate = 150000`) hacia `RENDER_EXTERNAL_URL` (por defecto `https://psjm-239s.onrender.com/api/v1/psjm/health`).
   - Tras cada ping exitoso, `DataCleanupService` elimina registros con más de **1 año** de antigüedad en `horario`, `misas_particulares` y `misas_comunitarias` para cuidar el espacio gratuito de Supabase.

---

## 🛠️ Stack Tecnológico

| Aspecto | Tecnología / Detalle |
|---|---|
| **Lenguaje** | Java 17 LTS (`JavaLanguageVersion.of(17)`) |
| **Framework** | Spring Boot 3.4.2 + Spring WebFlux (reactivo) |
| **Seguridad** | Spring Security + JWT (`jjwt 0.11.5`) + BCrypt |
| **Build Tool** | Gradle 9.5.1 (`gradlew`) |
| **Base de Datos** | Supabase (PostgreSQL consumido vía API REST `/rest/v1/*`, sin JPA local) |
| **Documentos / Reportes** | Apache POI `poi-ooxml 5.4.0` (`.docx` y `.xlsx`) |
| **Correo Transaccional** | Brevo API HTTP v3 (`POST https://api.brevo.com/v3/smtp/email`) |
| **Contenedor** | Docker multi-stage (`gradle:9.5.1-jdk17` → `eclipse-temurin:17-jre-alpine`) |

---

## ☁️ Plataforma, Servicios Externos y Limitaciones Gratuitas

Todos los servicios de infraestructura operan actualmente en **planes gratuitos**. Es importante conocer dónde se administra cada uno, cómo interactúa con el sistema y sus límites:

### 1. Backend — Render
- **Panel de control:** https://dashboard.render.com/
- **Qué hace y cómo se usa:**
  - Aloja y ejecuta el contenedor Docker definido en [Dockerfile](./Dockerfile).
  - Toma el código directamente desde GitHub (`psjm26/PSJM`), compila el `.jar` y arranca con memoria elástica (`-XX:MaxRAMPercentage=80.0 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError`) en el puerto `8080`.
  - Desde el dashboard de Render (**Environment → Environment Variables**) se inyectan las claves secretas (`SUPABASE_URL`, `SUPABASE_KEY`, `JWT_SECRET`, `BREVO_API_KEY`, `BREVO_FROM`, etc.) sin guardarlas en el código.
- **Limitaciones del plan gratuito:**
  - **Recursos reducidos:** **512 MB de RAM** y **~0.1 vCPU compartida** (con `-XX:MaxRAMPercentage=80.0`, la JVM usa ~400 MB de RAM máxima).
  - **Suspensión por inactividad (*spin-down*):** Si no recibe tráfico entrante durante **15 minutos**, el servicio se apaga; la siguiente petición tarda **~1 minuto** en despertar (*cold start*). *(Nota: un auto-ping interno como `KeepAliveService` mantiene actividad dentro del proceso, pero si Render suspende la instancia por falta de tráfico externo, un monitor externo o nueva petición la despierta).*
  - **750 horas gratuitas/mes** por workspace (suficientes para 1 servicio web al mes).
  - **Disco efímero:** No hay almacenamiento persistente local; cualquier archivo creado en disco se pierde al reiniciar o redesplegar (por eso los datos van a Supabase y las plantillas viven dentro de `src/main/resources/`).
  - **Ancho de banda:** 5 GB salientes al mes en el plan Hobby gratuito.

### 2. Base de Datos — Supabase
- **Panel de control:** https://supabase.com/dashboard/sign-in#
- **Qué hace y cómo se usa:**
  - Provee la base de datos **PostgreSQL** y su API REST (`/rest/v1/*`).
  - El backend se conecta mediante `SupabaseConfig` usando `SUPABASE_URL` y `SUPABASE_KEY`.
  - **Regla de seguridad:** `SUPABASE_KEY` **debe** ser la clave secreta de servidor (`sb_secret_...` o `service_role` legacy). `SupabaseConfig` rechaza al arrancar claves públicas (`anon` o publicables). Nunca expongas esta clave en el frontend Angular ni en GitHub.
  - **Tablas utilizadas por el backend:** `usuarios`, `recuperacion_claves`, `horario`, `misas_particulares`, `misas_comunitarias`, `bautizos`, `confirmaciones`, `matrimonios`, `proclamas_matrimoniales`, `avisos_parroquiales`.
- **Limitaciones del plan gratuito:**
  - **Almacenamiento máximo de base de datos: 500 MB** por proyecto. Si se llena, Postgres pasa a modo solo lectura (el backend detecta esto en `SacramentoService` y responde HTTP `507` con `"SUPABASE_STORAGE_FULL"`). Por esta razón `DataCleanupService` purga automáticamente horarios y misas mayores a 1 año.
  - **Pausa automática por inactividad:** Si el proyecto no recibe tráfico durante **7 días**, Supabase lo pausa automáticamente. Los datos **no se pierden**; para reactivarlo entra al dashboard y pulsa **Resume project**.
  - **Límites de transferencia y proyectos:** Máximo **2 proyectos activos** por organización, **5 GB** de egreso de BD + **5 GB** cacheados/mes, y **sin backups diarios automáticos** incluidos (si necesitas respaldo, hazlo manualmente desde el dashboard o CLI).
  - **Retención de logs:** Solo **1 día** en el plan gratuito.

### 3. Servidor de Correo — Brevo
- **Panel de control:** https://app.brevo.com/
- **Qué hace y cómo se usa:**
  - Envía los correos de recuperación de clave con el código de 8 dígitos desde `PasswordResetService`.
  - Usa la **API HTTP v3** de Brevo (`POST https://api.brevo.com/v3/smtp/email`) con el header `api-key` (no usa SMTP, evitando bloqueos de puertos SMTP en la nube).
  - En Brevo debes:
    1. Generar una API Key (`xkeysib-...`) en **SMTP & API → API Keys**.
    2. Verificar el correo o dominio remitente en **Senders, Domains & Dedicated IPs → Senders** y colocarlo en `BREVO_FROM`.
  - El correo se envía en HTML usando las imágenes empaquetadas en `src/main/resources/images/` (`LogoSJM.png` como emblema y `LogoMarcaAgua.png` como marca de agua al 20% de opacidad mediante `<img src="cid:...">`), más una alternativa en texto plano.
  - El correo presenta el usuario y el código de seguridad como texto destacado. Gmail, Outlook/Hotmail y otros clientes pueden ofrecer una acción propia de copiar según sus funciones inteligentes; el backend no puede crear ni garantizar ese botón dentro del correo.
- **Limitaciones del plan gratuito:**
  - **Máximo 300 correos por día** (no acumulables de un día a otro).
  - **Remitente verificado obligatorio:** `BREVO_FROM` debe coincidir con un remitente verificado en tu cuenta de Brevo.
  - **Pie de marca:** Los correos enviados desde el plan gratuito incluyen la firma/logo de Brevo (*Sent with Brevo*).
  - **Imágenes `cid:`:** Brevo vincula `cid:` únicamente en etiquetas `<img src="cid:nombre.png">`, no en propiedades CSS `background-image` (por ello `LogoMarcaAgua.png` se renderiza detrás del texto con `<img src="cid:LogoMarcaAgua.png">` y `max-height:0`).

### 4. Repositorio de Código — GitHub
- **Repositorio:** https://github.com/psjm26/PSJM
- **Qué hace y cómo se usa:**
  - Centraliza el código fuente del proyecto (`sjm/`) y actúa como fuente de despliegue continuo para Render: cada push a la rama configurada dispara una nueva compilación y despliegue en Render.
  - **Nunca subas secretos** (`SUPABASE_KEY`, `JWT_SECRET`, `BREVO_API_KEY`) al repositorio.
- **Limitaciones del plan gratuito:**
  - **Límite de tamaño por archivo:** GitHub bloquea archivos individuales mayores a **100 MB** (y advierte desde 50 MB); por eso el instalador de Windows en `src/main/resources/templates/instaladores/` está dividido en 5 partes `.rar`.
  - **GitHub Actions (si se agregan workflows):** 2,000 minutos/mes en repositorios privados (ilimitado en repositorios públicos).

---

## 🔐 Variables de Entorno (`application.yaml`)

Configura estas variables en **Render** (o en tu terminal local antes de ejecutar):

```yaml
supabase:
  url: ${SUPABASE_URL}                 # URL del proyecto en Supabase
  key: ${SUPABASE_KEY}                 # Clave sb_secret_... o service_role (NUNCA anon)

brevo:
  api-key: ${BREVO_API_KEY}            # Clave API de Brevo (xkeysib-...)
  from: ${BREVO_FROM}                  # Remitente verificado, ej: "Parroquia San Juan Macías <correo@dominio.com>"
  sender-name: ${BREVO_SENDER_NAME:Parroquia San Juan Macías}

app:
  jwt:
    secret: ${JWT_SECRET}              # Mínimo 32 bytes UTF-8 en producción
```

- Variable opcional automática en Render: `RENDER_EXTERNAL_URL` (usada por `KeepAliveService`; si no se define, usa `https://psjm-239s.onrender.com/api/v1/psjm/health`).
- Puerto local por defecto en `application.yaml`: `8081` (configurable con `PORT`; en `Dockerfile` se expone `8080`).
- Si migras desde configuraciones anteriores, elimina del hosting variables obsoletas como `RESEND_API_KEY`, `RESEND_FROM`, `EMAIL` y `PW`.

---

## 📁 Estructura del Proyecto

```text
sjm/
├── Dockerfile                              # Build Gradle + JRE 17 Alpine para Render
├── build.gradle                            # Dependencias (WebFlux, Security, JWT, POI)
├── README.md                               # Especificaciones y guía general (este archivo)
├── ENDPOINTS_REFERENCE.md                  # Catálogo de los 44 endpoints y DTOs
└── src/
    ├── main/
    │   ├── java/com/parroquia/sjm/
    │   │   ├── SjmApplication.java         # Arranque + @EnableScheduling
    │   │   ├── config/                     # SupabaseConfig, WebSecurityConfig, SecurityConfig, RequestLoggingFilter
    │   │   ├── controller/                 # ParroquiaSJMController, GlobalExceptionHandler
    │   │   ├── model/
    │   │   │   ├── dto/                    # Records DTO (BautizosDTO, HorarioDTO, Misas, UsuarioDTO)
    │   │   │   └── response/               # Respuestas estructuradas (Horario, MisasConsultaResponse, etc.)
    │   │   └── service/                    # Lógica de negocio (15 servicios)
    │   └── resources/
    │       ├── application.yaml            # Configuración central (Supabase, Brevo, JWT, puerto)
    │       ├── images/                     # LogoSJM.png, LogoMarcaAgua.png
    │       └── templates/
    │           ├── maqueta_constancia_*.docx
    │           ├── manuales/*.docx
    │           └── instaladores/*.rar
    └── test/java/com/parroquia/sjm/        # Pruebas unitarias y de contexto
```

---

## 🚀 Ejecución Local y Pruebas

Desde la carpeta `sjm/`:

```bash
# Ejecutar en desarrollo
./gradlew bootRun

# Ejecutar en otro puerto
./gradlew bootRun --args="--server.port=9090"

# Ejecutar pruebas unitarias
./gradlew test

# Compilar JAR de producción
./gradlew clean bootJar -x test
```

En Windows PowerShell usa `.\gradlew.bat` en lugar de `./gradlew`.

---

**Desarrollador:** Martin Cajo — **Proyecto:** Sistema de Gestión Parroquial (PSJM)
