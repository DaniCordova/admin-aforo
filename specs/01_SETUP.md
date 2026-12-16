# AFORO ADMIN — SETUP

> **Actualización de acceso vigente.** Sustituye las referencias anteriores a MFA, TOTP, QR y códigos de recuperación. El panel usa correo y contraseña, con alta por invitación y recuperación mediante enlace de un solo uso. Login y activación crean la sesión directamente. Las contraseñas nuevas requieren de 8 a 200 caracteres, mayúscula, minúscula, número y símbolo. Se mantienen permisos internos, CSRF, límites de intentos y sesiones revocables.

**Versión:** 1.1 | **Proyecto:** aforo-admin | **Documento normativo:** [01_CONTRACT.md](01_CONTRACT.md)

## 1. Instrucciones para el agente de implementación

Construir un monorepo nuevo e independiente para `admin.aforo.com.mx`. Leer CONTRACT completo antes de modificar código. El CONTRACT define reglas y alcance; este documento establece el orden técnico. No implementar AFORO WEB ni modificar AFORO APP dentro de este repositorio. No acceder a las bases tenant ni compartir código JPA de APP. No declarar integraciones reales que solo fueron probadas con mocks.

Antes de iniciar: revisar `git status`, archivos existentes y herramientas instaladas; preservar cambios del usuario; verificar versiones disponibles y compatibilidad de dependencias; registrar decisiones en `docs/adr`. No sobrescribir archivos sin revisar. Si el repo está vacío, inicializar la estructura propuesta. Si ya tiene código, adaptar respetando arquitectura y reglas. Ante diferencias con CONTRACT, documentar y resolver antes de cambiar reglas de negocio. Usar versiones exactas y lockfiles; no usar latest en despliegues. No guardar secretos, contraseñas, tokens o datos reales en Git.

## 2. Estructura del monorepo

```text
aforo-admin/
├── README.md
├── .gitignore
├── .env.example
├── backend/
│   ├── pom.xml
│   ├── mvnw
│   ├── mvnw.cmd
│   └── src/
│       ├── main/
│       │   ├── java/com/aforo/admin/
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── application-local.yml
│       │       ├── application-test.yml
│       │       ├── application-prod.yml
│       │       └── db/migration/
│       └── test/java/com/aforo/admin/
├── frontend/
│   ├── angular.json
│   ├── package.json
│   ├── package-lock.json
│   └── src/app/
├── contracts/
│   ├── admin-api.openapi.yaml
│   ├── app-integration.openapi.yaml
│   ├── landing-composition.openapi.yaml
│   └── fixtures/
├── docker/
│   ├── compose.yml
│   ├── backend.Dockerfile
│   ├── frontend.Dockerfile
│   └── nginx.conf
├── e2e/
│   ├── package.json
│   ├── playwright.config.ts
│   └── tests/
├── scripts/
├── docs/
│   ├── adr/
│   └── runbooks/
└── specs/
    ├── 01_CONTRACT.md
    └── 01_SETUP.md
```

No incluir frontend público ni API de compra. Los archivos de contratos OpenAPI son entregables obligatorios para coordinar los repositorios; mantener versiones compatibles y fixtures sin datos reales.

## 3. Herramientas y entorno

| Herramienta | Baseline |
|---|---|
| JDK | 25 |
| Spring Boot | 3.5.16 (verificar disponibilidad/compatibilidad) |
| Maven | Wrapper 3.9.x fijado |
| Node.js | 24 LTS compatible con Angular 21.2 (verificar matriz y fijar versión) |
| npm | 11.x, fijar versión del equipo |
| Angular | 21.2 |
| TypeScript | 5.9 |
| RxJS | 7.8 |
| PostgreSQL | 16 |
| Redis | 7 |
| Docker Compose | v2 |
| E2E | Playwright + TypeScript, versión fijada |

Mantener las tecnologías de AFORO APP para facilitar mantenimiento, sin requerir que ambos sistemas se actualicen juntos. Si una versión exacta no es resoluble o tiene incompatibilidades, documentar la variante compatible; no improvisar cambios mayores.

Puertos locales. Reutilizar PostgreSQL de APP y separar los demás servicios de ADMIN.

| Servicio ADMIN | Host | Puerto contenedor |
|---|---|---|
| Angular | 4300 | 80 en imagen producción |
| Backend | 8082 | 8082 |
| PostgreSQL de APP (compartido) | 5433 | 5432 |
| Redis | 6380 | 6379 |
| Correo de desarrollo (opcional Mailpit) | 8026 UI / 1026 SMTP | 8025 / 1025 |

Angular SPA no necesita SSR para administración privada. Usar proxy local `/api` -> `http://localhost:8082`, evitando CORS innecesario. APP base local propuesta `http://localhost:8081`; integración mock por defecto en local hasta que existan los endpoints internos. En producción la URL se configura explícitamente.

## 4. Fase 0 — Bootstrap técnico

### 4.1 Backend

Generar Spring Boot Maven con Java 25 y paquetes `com.aforo.admin`. Dependencias: web, validation, security, data-jpa, PostgreSQL, Flyway core + módulo PostgreSQL, actuator, Redis, Spring Session JDBC (sesiones persistentes), mail si se elige SMTP, pruebas de Spring Security y Testcontainers PostgreSQL/Redis. Añadir cliente OAuth2 si se confirma client credentials. Usar BOM de Boot, no fijar manualmente transitivas sin razón. Seleccionar librería TOTP mantenida y revisar compatibilidad; no implementar algoritmos criptográficos caseros.

Crear `AforoAdminApplication`, perfiles, configuración de Jackson snake_case, Bean Validation, error handler, `X-Request-Id`, Clock inyectable, paginación, logging estructurado y health/readiness. Usar Flyway al arranque en entorno local y proceso controlado en producción. `spring.jpa.hibernate.ddl-auto=validate`; desactivar open-in-view; no crear esquema por Hibernate. Configurar timeouts del pool y cliente HTTP.

### 4.2 Frontend

Desde raíz (solo si frontend no existe), ejecutar con versión del CLI fijada a una versión resoluble 21.2.x:

```powershell
npx --yes @angular/cli@21.2 new aforo-admin-web --directory frontend --routing --style=scss --standalone --skip-git --package-manager npm --ssr=false
```

Verificar opciones CLI de la versión instalada antes de ejecutar. Mantener strict TypeScript y templates, standalone components, lazy routes, formularios reactivos, HttpClient y Angular CDK drag/drop. Usar componentes UI coherentes (Angular Material compatible es una opción, no requisito de negocio). No duplicar frameworks CSS. Configurar proxy, scripts `start`, `build`, `test`, lint y formato. Asegurar que angular.json tenga un target de pruebas funcional.

### 4.3 Infraestructura local

Usar el servidor de APP y verificar la base `aforo_platform` antes de iniciar ADMIN. El propietario de plataforma prepara `aforoadm` y los roles de la sección 5.1. Crear `docker/compose.yml` solo con `cache` y opcional `mail`, proyecto `aforo-admin`, healthchecks y puertos en loopback. Leer credenciales propias desde variables. Redis solo contiene datos prescindibles. Para desarrollo aislado usar PostgreSQL de prueba con la misma distribución de esquemas.

Ejemplo `.env.example` (valores vacíos deben configurarse, excepto defaults no sensibles):

```dotenv
AFORO_ADMIN_DB_NAME=aforo_platform
AFORO_ADMIN_DB_SCHEMA=aforoadm
AFORO_ADMIN_DB_USER=aforo_admin_runtime
AFORO_ADMIN_DB_PASSWORD=
AFORO_ADMIN_DB_URL=jdbc:postgresql://localhost:5433/aforo_platform?currentSchema=aforoadm
AFORO_ADMIN_REDIS_HOST=localhost
AFORO_ADMIN_REDIS_PORT=6380
AFORO_ADMIN_REDIS_PASSWORD=
AFORO_ADMIN_APP_BASE_URL=http://localhost:8081
AFORO_ADMIN_APP_INTEGRATION_MODE=stub
AFORO_ADMIN_APP_CLIENT_ID=
AFORO_ADMIN_APP_CLIENT_SECRET=
AFORO_ADMIN_APP_TOKEN_URL=
AFORO_ADMIN_SERVICE_ISSUER=
AFORO_ADMIN_SERVICE_AUDIENCE=
AFORO_ADMIN_MFA_ENCRYPTION_KEY=
AFORO_ADMIN_PUBLIC_URL=https://admin.aforo.com.mx
AFORO_WEB_PUBLIC_URL=https://aforo.com.mx
AFORO_ADMIN_MAIL_HOST=localhost
AFORO_ADMIN_MAIL_PORT=1026
AFORO_ADMIN_MAIL_FROM=
```

Variables sugeridas: mapearlas explícitamente en Spring; los valores no se cargan automáticamente desde `.env` en procesos Maven. Crear script local PowerShell que importe el archivo de forma segura (no eval ni impresión de valores), o configurar variables en cada terminal/IDE. Ignorar `.env`, artefactos, dumps, secretos y resultados con datos sensibles.

### 4.4 Verificación inicial

```powershell
java -version
node --version
npm.cmd --version
docker compose version
docker compose --env-file .env -f docker/compose.yml up -d cache mail
docker compose --env-file .env -f docker/compose.yml ps
```

Terminal backend (variables de entorno previamente cargadas):

```powershell
Set-Location backend
$env:SPRING_PROFILES_ACTIVE='local'
.\mvnw.cmd spring-boot:run
```

Terminal frontend:

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd start
```

Validar `http://localhost:8082/actuator/health` y `http://localhost:4300`. Configurar endpoint readiness y proxy antes de dar por terminada esta fase. Los comandos son instrucciones para el repo a construir, no evidencia de ejecución actual.

## 5. Fase 1 — Persistencia, seguridad e IAM

### 5.1 Migraciones

Crear el esquema una sola vez mediante el aprovisionamiento de plataforma. Dar USAGE a los roles de ejecución y DML solo sobre las tablas de su aplicación. Separar roles de migración con CREATE en el esquema. Revocar permisos generales de PUBLIC sobre los objetos y comprobar permisos efectivos. ADMIN no recibe credenciales tenant ni permisos sobre tablas de public. APP usará nombres calificados para el directorio y conservará su esquema predeterminado actual.

En ADMIN configurar Flyway con schemas y default-schema en `aforoadm`, table en `flyway_admin_history`, create-schemas=false y clean-disabled=true. Usar baseline explícito en versión 0 si el esquema ya contiene el directorio y se verificó la ausencia de tablas ADMIN. No activar baseline automático. Configurar Hibernate y Spring Session JDBC en aforoadm. Mantener intacto el historial Flyway de plataforma. Crear migraciones de ADMIN desde V1 con estos nombres sugeridos.

| Migración | Contenido |
|---|---|
| V1__platform_iam.sql | usuarios, roles, permisos, asociaciones, MFA, códigos, tokens, sesiones JDBC y locks IAM |
| V2__audit_and_idempotency.sql | auditoría e idempotencia persistente |
| V3__landing.sql | secciones, borrador, placements, versiones, estado, override y lock editorial |
| V4__promotions.sql | campañas, registros de pagos, checks e índices |
| V5__initial_configuration.sql | permisos/roles, secciones y configuración vacía inicial |

Adaptar SQL de Spring Session JDBC al esquema real y gestionarlo por Flyway; desactivar inicialización automática duplicada. Sembrar roles y permisos sin usuarios/contraseñas fijas. No modificar migraciones aplicadas. Todos los constraints, revisiones y referencias compuestas descritos en CONTRACT son obligatorios. La validación cross-table de solapamiento se hace con bloqueo transaccional único editorial y consultas de intervalos `[start,end)`; bloquear siempre en el mismo orden. Un índice único por posición sin intervalo no basta para campañas futuras. Probar carreras con PostgreSQL real, no H2. Mantener historial de versiones y auditoría append-only.

### 5.2 Paquetes Java

```text
com.aforo.admin/
  auth/{api,application,domain,infrastructure}
  iam/{api,application,domain,infrastructure}
  catalog/{api,application,domain,infrastructure}
  landing/{api,application,domain,infrastructure}
  promotions/{api,application,domain,infrastructure}
  audit/{api,application,domain,infrastructure}
  dashboard/{api,application}
  integration/app/{client,dto,config,stub}
  integration/web/{api,security}
  shared/{api,security,persistence,config,time}
```

Nombres orientativos. Evitar capas vacías y dependencias cíclicas. Controladores no acceden directamente a repositorios; servicios de aplicación coordinan transacciones y validaciones. Entidades no se serializan en REST. Usar DTO separados y mappers explícitos. Los módulos comparten interfaces de dominio necesarias, no manipulan tablas ajenas directamente.

### 5.3 Seguridad

Implementar dos cadenas Spring Security claramente separadas: interfaz humana con sesión/CSRF, y rutas `/api/v1/internal/**` con autenticación de servicio, audiencia y scopes, stateless. No permitir fallback de una identidad a otra. Denegar por defecto rutas no declaradas; permitir solo login/activación/recuperación y health mínimo sin sesión. MFA no se omite en local; los tests pueden establecer principals de prueba controlados. Configurar cookie de sesión host-only, HttpOnly, SameSite, Secure en producción; Angular puede leer solo cookie CSRF específica o endpoint CSRF, jamás cookie de sesión. Proteger también login frente a CSRF mediante mecanismo compatible con SPA. Rotar sesión al completar MFA. Revocar sesiones de un principal mediante índice de Spring Session; validar estado y revisión de seguridad si existe carrera.

Desarrollar login, desafío MFA corto y de un solo uso, activación, recuperación, logout, `/auth/me`, rate limit y permisos. Cifrar secreto TOTP con AEAD y clave externa, separar hash de recuperación de token de sesión. Controlar replay TOTP incluso entre instancias mediante persistencia/lock. Tokens de invitación/recuperación: aleatorios criptográficos, hash persistente, TTL configurable (propuesta 24 h invitación, 30 min recuperación), consumo atómico. Configurar correo mediante interfaz `AdminMailSender` y adaptador SMTP; local Mailpit o capturador de test, prod SMTP/servicio acordado. No reutilizar token del servicio de notificaciones de APP. Registrar fallo de entrega y habilitar reenvío seguro con token anterior invalidado. No devolver enlaces a clientes no autorizados.

### 5.4 Bootstrap del propietario

Crear comando administrativo de ejecución única, por ejemplo perfil `bootstrap-owner` en modo no web, que acepta correo/nombre mediante entrada segura y emite invitación de activación a correo autorizado. Solo permite inicializar si no existe administrador, bajo bloqueo IAM; no crea contraseña predeterminada. Cerrar proceso después del resultado, no mantener endpoint bootstrap expuesto. Recuperación del último administrador requiere procedimiento operacional auditado y no un bypass HTTP. Documentar comando final y configuración en runbook.

### 5.5 Entrega y pruebas

Implementar matriz de permisos del CONTRACT, administración de usuarios y auditoría. Tests de login, MFA, sesión, revocación, CSRF, rate limit, expiración, replay, roles, último administrador concurrente e identidades de servicio. Probar con configuración real de seguridad, no solamente mocks de controlador. No continuar a módulos de edición sin autorización backend funcional.

## 6. Fase 2 — Integración con AFORO APP

### 6.0 Cambios coordinados en el repositorio Aforo

Estas tareas pertenecen al backend APP. El stub permite avanzar en ADMIN, pero no prueba el flujo de escritura.

1. Revisar `backend/src/main/resources/db/migration/platform` y `tenant`. Agregar migraciones nuevas en la siguiente versión libre de cada serie. Plataforma crea las cinco tablas del CONTRACT §8.1 con nombres calificados, restricciones, índices por empresa y estado, versión y sync_status. Cada tenant añade recibos con operation_id único, entidad, versión y huella. No modificar migraciones aplicadas.
2. Preparar una importación repetible en modo diagnóstico. Cruzar organizations, user_email_index y event_slug_registry con users y events de cada datasource_key, incluidas bajas. Detectar UUID repetidos por tipo, correos o slugs normalizados en conflicto, índices huérfanos, empresas faltantes y tenants inaccesibles. Reportar sin exponer secretos. Bloquear el corte hasta resolver diferencias sin reasignación automática.
3. Respaldar plataforma y tenants y probar restauración. Pausar escritores antiguos y trabajos durante la carga final. Importar empresas primero y luego usuarios y eventos conservando UUID, fechas y estados. Marcar APPLIED solo tras verificar correspondencia. Repetir el proceso y comparar conteos, claves y campos comunes por empresa. Habilitar exclusivamente los escritores nuevos. Antes de reabrir, si hay diferencias, abortar el corte. Después del corte detener escrituras y conciliar operaciones pendientes antes de cualquier reversión.
4. Adaptar `TenantAdminProvisioningService`, `InvitedStaffUserProvisioner` y `EventAdminService`. Sustituir la generación automática de UUID de User y Event por ID asignado y persistencia explícita de altas. Separar las tres transacciones del CONTRACT §8.2. No envolver la coordinación con una transacción tenant. Crear layout de asientos junto al evento en el tenant. Aplicar también a importaciones y demás escritores.
5. Usar la normalización de APP y restricciones únicas de PostgreSQL. Adaptar `UserEmailIndexUpserter` y `EventSlugRegistry` para verificar dueño y finalizar la reserva en la misma conexión de plataforma. Mientras se procesa un cambio conservar ambas claves mediante la fila central y el índice anterior. Comprobar ambos al reservar bajo bloqueo por clave en orden estable. Prohibir sustitución de otro titular. Validar también el estado de empresa en login, acceso y catálogo.
6. Procesar pendientes con bloqueo de reclamación corto, vencimiento recuperable y reintentos acotados con espera creciente. Guardar datos comunes versionados para reproducir la operación. Tras caída verificar primero el recibo tenant. Si falta material privado necesario para un alta, retomar el flujo seguro de activación de APP o solicitar reenvío autenticado con la misma clave. No guardar secretos en la cola. Despachar invitaciones con deduplicación tras la confirmación.
7. Ejecutar conciliación periódica y bajo demanda por empresa. Comparar IDs, claves, versiones, estados y registros de resolución. Reintentar solo operaciones verificables, aislar conflictos y registrar actor, motivo y resultado. Alertar por fallos y antigüedad de pendientes. Probar CP-ADMIN-37 a 42 con una plataforma y dos bases tenant en PostgreSQL, incluyendo caída de ADMIN.

### 6.1 Puerto de integración

Definir `AppCatalogPort` con `listOrganizations`, `getOrganization`, `listEvents`, `getEvent`, `resolveEvents` y estado de fuente. Crear DTO snake_case acordado en `contracts/app-integration.openapi.yaml`. La implementación HTTP debe tratar por separado NOT_FOUND, INELIGIBLE, errores 401/403, 429 y 5xx. Usar cliente REST de Spring con timeout y presupuesto total, credenciales M2M y request ID. Reintentar solo lecturas transitorias con backoff acotado; no reintentar indiscriminadamente 4xx. Validar URI base fija y evitar URLs arbitrarias introducidas por usuarios.

Implementar `StubAppCatalogAdapter` para local/test, con al menos dos organizaciones, eventos publicados y no elegibles, estados de agotado y slug cambiado, fallos simulables. Fixtures en `contracts/fixtures`. Mostrar banner permanente de modo simulado en ADMIN. El perfil prod falla al iniciar si `stub` está activo o faltan credenciales obligatorias. No recurrir silenciosamente a stub si APP real falla.

### 6.2 Dependencia externa requerida

Implementar en APP las tres operaciones internas del CONTRACT §6.1. Listar empresas y eventos confirmados del directorio. Resolver por lote contra el tenant para elegibilidad actual. Mapear empresa_id a organization_id, id a event_id, title a name, event_date a event_start_at y banner_url a cover_image_url. Para WEB ampliar EventCatalogService y el DTO público con organization_id, filtrar referencias compuestas antes de COUNT y LIMIT por tenant y ordenar globalmente por fecha, evento y empresa. Probar autenticación M2M, aislamiento y contratos consumidor/proveedor sin exponer datos privados.

### 6.3 Catálogo y dashboard

Implementar endpoints administrativos de lectura, paginación y filtros. Cache de listados TTL 30 s configurable, invalidación/expiración y marcado de stale; no usar caché para validar publicación o activación. Limitar tamaño de páginas y lotes. Para dashboard, distinguir conteos globales completos de parciales y datos de ADMIN frente a APP; evitar recorrer todas las páginas por cada solicitud si el proveedor no soporta agregados (mostrar no disponible). Evitar N+1 para resolver referencias. No duplicar inventario. Los slugs actuales se resuelven por referencia estable.

Pruebas: dos organizaciones, eventos no elegibles, 404, 503, timeouts, datos incompletos, cambios de slug, filtros, paginación, cache caducada y scope incorrecto.

## 7. Fase 3 — Landing editorial

### 7.1 Servicios

Implementar `LandingDraftService`, `LandingPublicationService`, `LandingCompositionService`, `EventVisibilityService` y repositorios correspondientes (nombres propuestos). Mantener una única función de composición determinista reutilizada por vista previa, dashboard efectivo y endpoint WEB. Inyectar Clock y capturar `now` una vez por operación. No usar reloj del navegador como autoridad.

Guardar borrador: validar formato, secciones/capacidades, duplicados, posiciones contiguas y referencias; resolver lote contra APP; transacción con comparación de revisión; sustituir placements; incrementar revisión; auditar. Evitar mantener transacciones abiertas durante llamadas HTTP: resolver datos antes, adquirir lock, volver a comprobar versión/restricciones locales. La elegibilidad externa puede cambiar después de validar; revalidar al consumir, no prometer atomicidad distribuida. Publicación: misma estrategia, lock editorial y revisión vigente, instantánea inmutable, cambio de puntero y auditoría en una transacción. Idempotencia de publicación persistente en la misma transacción de negocio. Restauración copia instantánea a borrador nuevo con revisión incremental. Ocultamientos son tabla separada inmediata, no se revierten con restaurar landing.

### 7.2 Algoritmo de composición (pseudocódigo)

```text
now = clock.instant()
state = readCoherentLocalSnapshot()  // versión, overrides, campañas, límites
refs = unique(state.placementRefs + state.relevantPromotionRefs)
resolved = app.resolveEventsInBatches(refs)  // datos frescos, límite 100/lote
if dependencyUnavailable: return 503
eligible = resolved where eligible and not hidden
campaigns = enabled, within [start,end), paid-or-editorial, eligible
reserve slots for campaigns; campaign refs take precedence over all manual refs
for section in HERO, FEATURED, UPCOMING:
    fill campaign reserved slots, sorted by position
    fill free slots with valid manual refs in stored order
    skip refs already used or reserved by campaigns elsewhere
    compact presentation order; mark sponsored only for PAID campaigns
return version, sections, hidden refs, generated_at,
       valid_until=min(now+30s, nextRelevantBoundary)
```

Para UPCOMING, aplicar límite de fijados, no limitar catálogo restante. Las exclusiones orgánicas se forman con ocultos y todas las referencias efectivamente mostradas en posiciones especiales/fijadas. No inventar totales del catálogo. Capturar snapshot local coherente con transacción de lectura corta, después resolver APP; si cambió revisión/override durante resolución, repetir acotadamente o retornar 503. Valid_until no se renueva con resultados obsoletos; si vence durante respuesta, recalcular. Pruebas de orden estable, duplicados, capacidad, carreras y ocultamiento.

### 7.3 API

Implementar endpoints sección 7 CONTRACT, errores REVISION_CONFLICT y CAPACITY_EXCEEDED, y preview sin persistencia. El endpoint de preview acepta propuesta de placements y devuelve errores por referencia; jamás guarda o cambia la configuración activa. Documentar cuerpos, query params, códigos de error, seguridad y ejemplos en OpenAPI. Para cambios de visibilidad exigir motivo. Exponer historial con paginación y actor. Probar que guardar y restaurar no alteran publicada.

## 8. Fase 4 — Promociones

Implementar entidad, enums, servicio de transiciones, registros de pago y consulta efectiva. Reutilizar lock editorial para crear, editar, reanudar, activar pago y publicar. Validar intervalos en UTC, límites de slots, solapamientos por evento o sección/posición y estado permitido. Excluir campaña cancelada de reservas futuras; las pausadas liberan exposición y requieren revalidar al reanudar. Definir en pruebas que campañas habilitadas futuras incluso pendientes de pago reservan posición, pero no aparecen hasta pago. No permitir volver a PENDING una campaña ya pagada sin proceso explícito futuro; correcciones monetarias quedan fuera de MVP. Para campañas PAID no permitir cambiar importe acordado después de registrar pago; cancelar y crear una nueva si es necesario, sin borrar registro anterior ni asumir reembolso. Mantener datos sensibles solo en API humana autorizada.

Calcular estado en función de Clock y reglas de CONTRACT, no cron como condición de aparición. Registrar pagos manuales con referencia y fecha, actor y revisión; no integrar pasarela. Alta y transiciones auditadas; idempotencia persistente para alta. Actualización de campaña activa y pausa pueden afectar composición de inmediato; interfaz debe advertir. Indicador delivery_status distingue evento inelegible, oculto y error de dependencia. Las métricas de exposición real y ventas atribuidas no se inventan ni se incluyen en MVP.

Pruebas con reloj fijo: inicio exacto, fin exacto, solapamiento contiguo permitido, pago pendiente, editorial, pausa, reanudación en slot ocupado, cancelación irreversible, carrera de reservas, ocultamiento, expiración y retorno editorial/orgánico. Integración real PostgreSQL para locks.

## 9. Fase 5 — Panel Angular

### 9.1 Estructura

```text
src/app/
  core/
    auth/             # sesión, MFA, guards, interceptors, permisos
    api/              # cliente REST, DTO, errores, request ID
    config/
  layout/shell/
  shared/
    components/       # tabla, filtros, diálogo, estados de carga/error
    models/
  features/
    auth/
    dashboard/
    organizations/
    events/
    landing/
      pages/
      components/     # catalog-picker, section-board, placement-card, preview
      data-access/
      state/
    promotions/
    users/
    audit/
```

Usar fachadas/data-access por módulo; componentes de presentación reciben modelos de pantalla, no DTO sin adaptar. Signals para estado local derivado y RxJS para solicitudes y cancelación. No introducir NgRx salvo necesidad demostrada. HttpClient con interceptor CSRF y errores; 401 expira sesión y conduce a login; 403 pantalla de acceso denegado; 409 conserva borrador local y ofrece recargar/comparar; 503 permite reintento explícito. No guardar secretos ni JWT en localStorage. Usar `withCredentials` solo si arquitectura lo necesita; preferir mismo origen.

### 9.2 Pantallas

| Ruta | Contenido |
|---|---|
| /login | credenciales, desafío MFA, recuperación |
| /activate | invitación y enrolamiento |
| /dashboard | KPIs, estado de APP, vigencias |
| /organizations | tabla global, filtros, detalle |
| /events | catálogo global, filtros, detalle, enlace público |
| /landing | editor, borrador, publicada, vista previa, historial |
| /promotions | campañas, filtros, alta, detalle, transiciones, pago |
| /users | usuarios, roles, invitación, desactivación |
| /audit | tabla paginada de auditoría |

Menú lateral responsive, encabezado con sesión y ambiente, componentes reutilizables de tabla, paginación, formularios, skeletons, toast accesible y diálogos confirmación. Mantener español, fechas según zona configurada, importes MXN. Guards y menú comparten política de permisos; backend sigue siendo autoridad. Diferenciar sin resultados, sin permisos, error y datos stale.

### 9.3 Editor visual

Implementar Angular CDK `cdkDropList` y `cdkDrag` en listas conectadas. Tres áreas HERO, FEATURED, UPCOMING fijados; catálogo de selección con búsqueda paginada. Arrastrar del catálogo agrega referencia, mover entre listas elimina de origen, reordenar actualiza índices; no mutar el catálogo fuente. Bloquear duplicados y cupo antes de aceptar drop, con mensaje. Proveer botones agregar/quitar/subir/bajar y selección de destino para teclado. Cada tarjeta muestra portada fallback, nombre, organización, fecha, estado elegibilidad, campaña activa y posición.

Estado local: `draftRevision`, `publishedRevision`, `placements`, `initialPlacements`, `dirty`, `saving`, `publishing`, `preview`, `errors`. Guardar mediante PUT con expected_revision; al éxito reemplazar estado base con servidor. No guardar automáticamente sin indicación. Preview consume configuración local sin publicarla; toggle escritorio/móvil, presentación equivalente a layouts futuros de WEB sin implementar landing real. Publicar requiere borrador guardado, confirmación y nueva validación. Advertir navegación si dirty. Conflicto 409 no sobrescribe cambios del servidor; conservar copia local y ofrecer recarga/comparación manual. Diferenciar campañas efectivas de posiciones editoriales en preview. Historial permite ver y restaurar a borrador.

### 9.4 Promociones y usuarios

Formulario reactivo campaña: organización/evento mediante buscador, nivel, origen, posición, inicio/fin, zona horaria, importe, notas. Campos condicionales por origen. Validación cliente informativa y servidor definitiva. Pago separado con permiso y confirmación. Mostrar estado efectivo y motivo de supresión. No usar selección del navegador para definir autoridad sobre permiso. Usuario: invitación, estado, rol, revocación; último admin bloqueado en servidor. MFA: QR local generado desde secreto de enrolamiento, no enviar secreto a API externa de QR; mostrar códigos de recuperación solo una vez.

## 10. Fase 6 — Integración AFORO WEB

Implementar `GET /api/v1/internal/landing/composition` con scope `landing.read`, autenticación de servicio, response schema versionado y cache control privado/no-store según infraestructura. No usar cookie humana ni exponer API interna a navegador. El futuro servidor de AFORO WEB consulta esta API con credencial propia. Crear `contracts/landing-composition.openapi.yaml` y fixtures para vacío, editorial, PAID, expirado, oculto y 503. Añadir cliente de prueba de contrato dentro de tests (no crear frontend WEB).

Documentar para el siguiente repositorio: origen del slug y tarjetas APP, URL `https://aforo.com.mx/eventos/{slug}`, orden/etiquetas, exclusiones antes de paginar, límite de frescura, conducta ante caída y ausencia de información privada. Composición vacía inicial sigue habilitando orgánico. Validar que los secretos de WEB nunca se incluyan en bundle público. La producción requiere que APP y WEB cumplan los contratos; si WEB aún no existe, probar consumidor de referencia y señalar dependencia pendiente.

## 11. Pruebas y QA

Mapear los 36 casos de aceptación CP-ADMIN del CONTRACT a pruebas automatizadas y/o manuales identificadas. Mantener matriz `docs/qa-matrix.md` con ID, suite, precondiciones, datos, esperado y evidencia real; no marcar PASS sin ejecución.

| Suite | Cobertura mínima |
|---|---|
| JUnit/Mockito | estado efectivo, composición, validadores, Clock, permisos y errores |
| Spring Boot + Testcontainers | Flyway, repositorios, locks, publicación atómica, MFA, sesiones, idempotencia |
| MockMvc con seguridad | contratos, CSRF, 401/403, campos privados, M2M |
| Stub HTTP / contrato | APP paginación, resolución, timeout, 429/503, campos y slugs |
| Angular unit/component | formulario, selección, drag/drop, dirty, conflictos, guard y errores |
| Playwright E2E | login/MFA, roles, usuarios, catálogo, ordenar, publicar, ocultar, campañas |
| Prueba proveedor/consumidor | APP real y composición WEB mediante contrato |

E2E usa cuentas y secretos TOTP de fixtures exclusivos de test; no desactivar MFA ni seguridad en producción para automatizar. Usar `data-testid` estable, selectores accesibles y estado aislado por prueba. No usar sleeps arbitrarios; esperar condiciones verificables. Probar escritorio y viewport móvil. Datos: dos organizaciones, seis o más eventos con combinaciones de elegibilidad, tres usuarios/roles, dos campañas conflictivas y reloj fijo. Añadir tests de concurrencia real con dos transacciones y barrera controlada. Simular fallos de dependencia sin hacer peticiones al entorno productivo.

Comandos esperados al finalizar (ajustar scripts reales y documentar):

```powershell
Set-Location backend
.\mvnw.cmd verify
Set-Location ..\frontend
npm.cmd ci
npm.cmd run lint
npm.cmd run test -- --watch=false
npm.cmd run build
Set-Location ..\e2e
npm.cmd ci
npx playwright install chromium
npx playwright test
```

`verify` incluye tests de integración si se configura Failsafe; no omitirlos en CI. Testcontainers requiere Docker operativo. Configurar Playwright webServer o servicios ya iniciados; fixtures deterministas, limpieza local y reportes HTML/JUnit. No usar bases de APP productivas. Verificar migración de BD vacía y actualización de BD de versión anterior. Medir latencia bajo carga representativa y reportar objetivos incumplidos, no asumir cumplimiento.

## 12. CI/CD y producción

Pipeline independiente del repositorio APP/WEB, agnóstico a proveedor (Azure DevOps o GitHub Actions según decisión). En PR: instalación reproducible, lint, compilación, pruebas unitarias, integración Testcontainers, E2E, validación OpenAPI, análisis de dependencias y secretos. Publicar resultados; bloquear merge por fallos obligatorios. Construir imágenes backend y frontend multistage, no root donde viable, versiones etiquetadas por commit, sin secretos en capas. Usar build reproducible y escaneo. No desplegar automáticamente a producción sin aprobación inicial.

Producción: `admin.aforo.com.mx` -> proxy TLS -> Angular estático y `/api` -> backend privado. Restringir CORS y Host, habilitar HTTPS/HSTS después de verificar dominio, CSP y headers, no cachear respuestas de auth. Actuator sensible en red privada. Ingreso M2M privado o protegido con OAuth2 y audiencia específica; no confiar solo en IP. PostgreSQL compartido con roles separados según §5.1 y restauración coordinada con APP. Redis y DB sin puertos públicos. Secret manager para claves MFA, credenciales y SMTP. Backups cifrados, prueba de restauración, monitoreo de disponibilidad y alertas. Deploy con migraciones compatibles hacia adelante; rollback de aplicación no implica revertir SQL destructivo. Publicar cambios de contrato con compatibilidad y coordinar consumidores.

## 13. Checklist de ejecución y entrega

Ver [resultados y alcance de las pruebas locales](01_RESULTADOS.md). Las fases parciales conservan su casilla abierta. El E2E se ejecuta desde Maven con Playwright en frontend/e2e.

- [ ] Fase 0: monorepo, tooling, infra local y health reproducibles.
- [ ] Fase 1: Flyway, auth, MFA, permisos, usuarios, owner bootstrap, auditoría e idempotencia.
- [ ] Fase 2: puerto APP, stub explícito, contratos y catálogo/dashboard.
- [ ] APP: directorio, carga verificada, altas centrales, recuperación y conciliación en dos tenants.
- [ ] Fase 3: borrador, publicación, versiones, visibilidad y preview.
- [ ] Fase 4: campañas, pago manual, reglas de vigencia/concurrencia.
- [ ] Fase 5: Angular completo, accesible, responsive y autorización coherente.
- [ ] Fase 6: API M2M de composición y pruebas de contrato WEB.
- [ ] Fase 7: matriz QA, CI, imágenes, runbooks y verificación de seguridad.
- [ ] Integración real con APP validada; si falta, documentar bloqueo y no liberar producción.
- [ ] README con instrucciones exactas probadas, variables y solución de fallos.
- [x] Entrega final con resumen de archivos, decisiones ADR, comandos ejecutados y resultados reales, pendientes y riesgos.

## 14. Decisiones y bloqueos iniciales

- Se revisó el código de APP en `../Aforo`. La configuración local de referencia es `backend/src/main/resources/application-dev.yml`. Validar los valores efectivos por entorno.
- Las rutas internas, las exclusiones antes de paginar y el flujo central previo a cada alta requieren cambios y pruebas en APP antes de producción.
- El mecanismo M2M, proveedor SMTP, infraestructura DNS/TLS, retención y política de backups requieren configuración del propietario. No inventar credenciales o dominios adicionales obligatorios.
- Decisiones de MVP: esquema aforoadm compartido por objeto, directorio central administrado por APP, bases tenant existentes, Spring Session JDBC, MFA obligatorio, 3/6/10 espacios, pagos manuales y elegibilidad verificada por APP.
- No implementar analítica publicitaria, autocontratación, pagos automáticos, AFORO WEB ni futuros módulos empresariales sin nuevos contratos.

Al finalizar cada fase, ejecutar pruebas correspondientes, actualizar checklist con evidencia y dejar el repositorio en estado compilable. Si una dependencia impide terminar, conservar lo implementado, documentar el punto exacto y distinguir pruebas simuladas de integración real.
