# AFORO ADMIN — CONTRACT

> **Actualización de acceso vigente.** Sustituye las referencias anteriores a MFA, TOTP, QR y códigos de recuperación. El panel usa correo y contraseña, con alta por invitación y recuperación mediante enlace de un solo uso. Login y activación crean la sesión directamente. Las contraseñas nuevas requieren de 8 a 200 caracteres, mayúscula, minúscula, número y símbolo. Se mantienen permisos internos, CSRF, límites de intentos y sesiones revocables.

**Versión:** 1.1 propuesta | **Estado:** especificación para implementación | **Dominio:** `admin.aforo.com.mx`

## 1. Propósito y límites

Construir el sistema interno de administración de la empresa AFORO como producto independiente. Su primera entrega permite gestionar usuarios internos, consultar organizaciones y eventos globales, administrar la composición de la landing pública y gestionar campañas editoriales y pagadas. Debe admitir nuevos módulos empresariales sin rediseñar la autenticación ni el núcleo.

Base revisada en `../Aforo/backend/src/main` (migraciones platform y tenant, altas de personal, eventos y catálogo). El esquema `aforoadm` y la sincronización son cambios propuestos que requieren ambos repositorios.

| Sistema | Propiedad de datos | Responsabilidad |
|---|---|---|
| AFORO APP | Directorio central en `aforoadm` y datos operativos por empresa | Altas centrales, sincronización, publicación, inventario y ventas |
| AFORO ADMIN | Usuarios internos, roles, configuración editorial, campañas, auditoría | Operación interna de la empresa |
| AFORO WEB | Presentación pública; sin autoridad sobre inventario ni campañas | Landing y detalle público por slug |

Compartir la base de plataforma con permisos por objeto. Mantener separados entidades JPA, credenciales de usuarios ni sesiones entre proyectos. AFORO ADMIN será monorepo propio con frontend Angular y backend Java. AFORO WEB tendrá su propio repositorio; no se implementará aquí. No crear eventos, modificar boletos, emitir cortesías, gestionar pedidos ni editar datos comerciales desde ADMIN en esta entrega. No duplicar el módulo de organizaciones de APP. No implementar cobros publicitarios automáticos, facturación fiscal, CRM, nómina ni atribución de ventas en este alcance.

## 2. Arquitectura y principios

- Java 25, Spring Boot 3.5.16 como baseline compatible con APP; Angular 21.2, TypeScript 5.9, RxJS 7.8; Maven, npm, PostgreSQL 16 y Redis 7. Verificar versiones y compatibilidad al inicializar; no adoptar dependencias sin justificación.
- Monolito modular: módulos auth, iam, catalog, landing, promotions, audit, dashboard, integration y shared. REST JSON snake_case. API versionada `/api/v1`.
- PostgreSQL de APP, base `aforo_platform`, esquema `aforoadm`. Redis para límites de solicitudes y caché prescindible. La configuración publicada y auditoría son persistentes en PostgreSQL.
- Producción: Angular y API administrativa bajo `https://admin.aforo.com.mx` (proxy `/api`); integración máquina a máquina mediante un ingreso protegido, preferentemente privado. No exponer credenciales de servicio al navegador.
- APP es fuente de verdad de datos comerciales y elegibilidad; ADMIN solo mantiene referencias `(organization_id,event_id)` y proyecciones de consulta. El slug es dato de navegación mutable, no clave primaria.
- El sistema no asume transacciones distribuidas entre bases. Toda mutación local es transaccional y las integraciones son idempotentes, con tiempos límite y reintentos acotados.

## 3. Actores y autorización

Roles internos independientes de `ADMIN`, `STAFF` u otros roles tenant de APP.

| Permiso | PLATFORM_ADMIN | CONTENT_MANAGER | AUDITOR |
|---|---|---|---|
| dashboard:read, catalog:read | Sí | Sí | Sí |
| landing:read | Sí | Sí | Sí |
| landing:write, landing:publish | Sí | Sí | No |
| promotions:read | Sí | Sí | Sí |
| promotions:write | Sí | Sí | No |
| promotions:payment_write | Sí | No | No |
| iam:read, iam:write | Sí | No | No |
| audit:read | Sí | No | Sí |

El propietario inicia como PLATFORM_ADMIN. No existe registro público. Alta por invitación, activación y baja lógica; correo único normalizado; impedir desactivar o degradar al último administrador activo (validación transaccional). Auditoría de cambios de permisos, revocación de sesiones y cambios de contraseña. Los controles Angular son de UX; el backend verifica cada permiso. Identidades de servicio no tienen roles humanos. Tokens de APP o compradores no son válidos aquí.

### Autenticación

Login correo/contraseña; MFA TOTP obligatorio antes de acceso administrativo, incluido propietario. Alta inicial con enlace o token de un solo uso, expiración y configuración de TOTP. Contraseñas con Argon2id o BCrypt con costo calibrado. Códigos de recuperación de un solo uso almacenados como hashes; recuperación administrativa auditada, sin bypass silencioso. No almacenar JWT en localStorage. Sesión de servidor con cookie opaca Secure, HttpOnly, SameSite=Lax en producción y protección CSRF en mutaciones; rotar identificador tras autenticación, revocar al cerrar sesión, cambio de contraseña, desactivación o cambio de rol. TTL inicial sugerido: 30 min inactividad, 12 h absoluto, configurable. Respuestas genéricas ante credenciales inválidas, rate limiting por cuenta/IP y sin registro de secretos. Desarrollo local puede ajustar Secure exclusivamente para HTTP localhost.

## 4. Módulos de la primera entrega

### HU01 — Acceso interno
Como empleado autorizado quiero iniciar sesión con MFA para acceder únicamente a las funcionalidades permitidas. Incluir login, activación, recuperación, cierre de sesión y expiración; rutas `/login`, `/activate`, `/dashboard`, `/403`, `/404`. No mostrar contenido privado antes de completar MFA.

### HU02 — Dashboard
Consultar número de organizaciones activas, eventos elegibles, campañas activas, programadas y pendientes de pago, ocupación de espacios y estado de sincronización. Los indicadores deben distinguir conteos de configuración y conteos efectivos. Sin inventar ingresos ni ventas; mostrar última actualización y datos parciales si la integración falla.

### HU03 — Usuarios internos
Listado, búsqueda, filtro por estado/rol, alta por invitación, edición de nombre y rol, desactivación, revocación de sesiones. No eliminar registros auditados. No mostrar hashes, secretos MFA ni códigos de recuperación. Un rol no autorizado obtiene 403 incluso por REST directo.

### HU04 — Organizaciones
Consultar listado global, buscar por nombre/identificador y filtrar por estado. Detalle de datos autorizados (nombre, identificador, estado, fecha de alta si disponible, número de eventos si disponible). Solo lectura. No consultar clientes, órdenes, credenciales o conexiones tenant. Mostrar fuente, fecha de sincronización y error si corresponde.

### HU05 — Catálogo global de eventos
Consultar eventos de todas las organizaciones, con filtros por organización, estado de publicación, categoría, ciudad, fecha, elegibilidad y promoción. Mostrar portada, nombre, slug, organización, recinto, ubicación, fechas, estado, precio mínimo cuando exista, disponibilidad informativa y enlace público. Abrir detalle de solo lectura. La URL será `https://aforo.com.mx/eventos/{slug}` con un único segmento codificado; no aceptar URLs arbitrarias de navegación. Datos faltantes se muestran como no disponibles. No confundir un catálogo vacío con una falla de APP.

### HU06 — Administrar composición de landing
Pantalla `/landing`: catálogo seleccionable, áreas de composición, vista previa escritorio/móvil, guardado de borrador y publicación explícita. Secciones iniciales fijas: HERO (hasta 3), FEATURED (hasta 6), UPCOMING (catálogo dinámico, con hasta 10 fijados). Capacidades propuestas y configurables por servidor, no por cliente. HERO usa presentación grande/carrusel; FEATURED tarjetas grandes; UPCOMING cuadrícula normal. Ordenar con drag and drop, mover entre secciones, quitar elementos, agregar por búsqueda y usar botones subir/bajar accesibles. Un evento no puede tener dos posicionamientos editoriales simultáneos en la misma configuración. No se permite insertar eventos inexistentes o inelegibles. Vista previa muestra datos reales o indica que no pudo consultarlos; no publica. La configuración inicial tiene secciones vacías y catálogo orgánico habilitado.

El borrador usa revisión incremental y control optimista; publicar crea una instantánea inmutable y cambia el puntero de configuración activa en una transacción. La configuración publicada no cambia al guardar borrador. Publicar exige confirmación, revisión vigente y validación contra APP. Historial de versiones; restaurar una versión crea un nuevo borrador, no reescribe historial. Mostrar los cambios no guardados y advertir al salir.

### HU07 — Visibilidad editorial
El administrador puede ocultar o rehabilitar un evento en la landing, con motivo obligatorio. Ocultar es una acción explícita de efecto inmediato, independiente de borradores; requiere `landing:publish`. No cambia el estado en APP ni cancela boletos. El ocultamiento afecta todas las secciones de la home y su listado orgánico; no equivale a eliminar el detalle público de APP ni a desindexarlo globalmente. Rehabilitar no supera restricciones de elegibilidad de APP. Auditar ambas acciones.

### HU08 — Campañas
Crear campañas para un evento existente, nivel PREMIUM (HERO) o FEATURED, origen PAID o EDITORIAL, posición, periodo, importe acordado, moneda MXN, estado de pago y notas internas. Fechas con offset, persistidas en UTC; UI usa zona seleccionada, por defecto America/Mazatlan. Inicio inclusivo y fin exclusivo. Importe decimal no negativo; PAID requiere importe positivo y estado PAID para tener exposición; EDITORIAL tiene importe cero y estado EXEMPT. No integrar pasarelas ni almacenar datos de tarjetas. El registro de pago es manual, requiere permiso, fecha y referencia administrativa; no representa factura ni conciliación bancaria. No exponer importe ni notas públicamente.

Editar campañas futuras y activas con revisión, pausar, reanudar y cancelar. No modificar campañas finalizadas/canceladas salvo notas de auditoría mediante operación separada futura. Estados operativos ENABLED, PAUSED, CANCELLED; estado efectivo calculado: CANCELLED > FINISHED (fin alcanzado) > PAUSED > SCHEDULED (antes de inicio) > PENDING_PAYMENT > ACTIVE. Un evento inelegible o sin cupo puede tener campaña ACTIVE pero `delivery_status=SUPPRESSED` con motivo. La vigencia se calcula en cada consulta, sin depender de cron. La UI advierte si una modificación tiene efecto inmediato. No se permiten campañas habilitadas solapadas para el mismo evento ni reservas solapadas de la misma sección/posición; validar bajo bloqueo de ámbito editorial en transacción. Reanudar revalida conflictos. Cancelar es irreversible. Rechazar reducir capacidad por debajo de reservas vigentes o futuras.

### HU09 — Entrega pública de posicionamiento
Exponer exclusivamente a AFORO WEB la configuración efectiva mediante API de servicio; no entregar datos privados. Resolver campañas, posicionamientos manuales y ocultamientos de forma determinista. WEB usará el catálogo público de APP y aplicará las reglas de composición; ADMIN no es proxy de compra. Ver sección 6.

### HU10 — Auditoría
Registrar cambios de usuarios, roles, sesiones revocadas, publicaciones, visibilidad, campañas y pagos. Consultar por actor, acción, entidad, rango y request ID. Incluir UTC, identificador y diferencias antes/después saneadas; evitar contraseñas, cookies, MFA, tokens y datos personales no necesarios. Sin edición/borrado por API. Retención inicial propuesta 12 meses, configurable por política antes de producción.

## 5. Reglas de elegibilidad y composición

1. APP determina si el evento es públicamente elegible: organización activa, publicado, no eliminado y dentro de las reglas temporales vigentes de catálogo. No derivar nuevos estados de evento sin confirmar sus enums reales. Actualmente APP limita visibilidad por ventana de venta; respetar esta regla inicialmente. Anunciar eventos antes de ventas requiere cambiar explícitamente el contrato de APP.
2. Un evento agotado puede aparecer si APP lo considera elegible; no inferir disponibilidad a partir de una campaña. Precios de tarjeta son informativos.
3. Ocultamientos locales prevalecen sobre campañas y posicionamientos. Eventos inelegibles se excluyen incluso si pagaron. No generar reemplazos comerciales ni reembolsos automáticamente; mostrar incidencias al operador.
4. Orden de resolución: campañas activas elegibles primero en su posición reservada; después colocaciones editoriales de la instantánea vigente rellenan espacios libres en su orden; finalmente eventos orgánicos fijados y catálogo restante por fecha ascendente y desempate estable por event_id y organization_id. Campañas PAID llevan etiqueta `Patrocinado`; EDITORIAL no. Si la misma referencia aparece en varias secciones, gana HERO > FEATURED > UPCOMING; una campaña activa desplaza la colocación editorial de ese evento aun si es de una sección inferior. Solo deduplicar dentro de home, no en el catálogo de búsqueda independiente.
5. Cuando finaliza/pausa una campaña, el evento recupera su colocación editorial válida si existe; en otro caso retorna a orgánico. Los huecos se compactan para presentación sin alterar reservas. No usar ranking aleatorio en MVP.
6. La paginación orgánica excluye todos los eventos ya visibles en secciones anteriores y todos los ocultos, antes de calcular resultados y total. WEB debe solicitar a APP paginación con exclusiones o un contrato equivalente; no filtrar solo la página recibida y afirmar totales correctos.
7. Si APP no está disponible, ADMIN muestra último estado marcado como desactualizado, bloquea publicaciones nuevas y no certifica elegibilidad. WEB no debe mostrar eventos promocionados cuya elegibilidad no pueda verificar conforme a su política de frescura. No utilizar caché indefinida ni permitir publicidad de eventos revocados.

## 6. Integración entre repositorios

### 6.1 Estado actual de APP y requisitos pendientes

APP ofrece `GET /api/v1/events` y detalle por slug. Al listado le falta identificar empresa y aplicar exclusiones antes del conteo y límite por tenant. Conservar `PageResponse`. Las rutas internas siguientes requieren implementación en APP. ADMIN consume datos comerciales por API sin abrir conexiones tenant.

| Método y ruta propuesta en APP | Uso |
|---|---|
| GET /api/v1/internal/platform/organizations | Listado global paginado, búsqueda/estado |
| GET /api/v1/internal/platform/events | Listado global paginado, filtros, datos editoriales y elegibilidad |
| POST /api/v1/internal/platform/events/resolve | Resolución por lote de referencias (lectura, máximo 100 por petición) |
| GET /api/v1/events | Catálogo público; confirmar filtros y exclusiones para WEB |

Autenticar con credencial de servicio separada, audiencia y scope `platform.catalog.read`, TLS, rotación y rate limit. Preferir OAuth2 client credentials con emisor confiable; si no existe, acordar autenticación M2M equivalente antes de producción. No reutilizar token de notificaciones. APP resuelve tenant internamente; ADMIN jamás envía claves de conexión. La integración de producción es bloqueante hasta que APP implemente y pruebe estos endpoints o un contrato equivalente documentado.

Respuesta de evento mínima propuesta:

```json
{"organization_id":"org-uuid","event_id":"event-uuid","slug":"rock-fest-2027","name":"Rock Fest","organization_name":"Organizador","publication_status":"PUBLISHED","eligible":true,"ineligibility_reason":null,"event_start_at":"2027-02-20T20:00:00-07:00","sales_start_at":null,"sales_end_at":null,"category_name":"Conciertos","venue_name":"Recinto","city":"Culiacán","state":"Sinaloa","cover_image_url":null,"minimum_ticket_price":450.00,"currency":"MXN","availability_status":"AVAILABLE","updated_at":"2026-12-16T18:00:00Z"}
```

Los IDs de empresa y evento son UUID. Los ejemplos usan marcadores. Los campos no existentes deben acordarse o devolverse null. `eligible` siempre explícito y calculado por APP. En lote: una respuesta por referencia, incluyendo NOT_FOUND/INELIGIBLE, sin convertir errores de dependencia en inexistencia. Paginación `content,page,size,total_elements,total_pages`; tamaño máximo 100; orden estable. Propagar request ID. No registrar tokens ni URLs con secretos.

APP consulta el directorio confirmado para listados con caché máxima de 30 s. Al publicar, activar o componer verifica empresa y elegibilidad vigentes contra el tenant. Ante fallos aplicar la sección 5.

### 6.2 Contrato de entrega ADMIN -> WEB

`GET /api/v1/internal/landing/composition` requiere scope de servicio `landing.read`, sin sesión humana. ADMIN resuelve las referencias configuradas contra APP y devuelve solo colocaciones válidas y exclusiones editoriales. WEB consulta catálogo y detalle de APP por su cuenta. WEB debe validar elegibilidad al renderizar y aplicar exclusiones antes de paginar. La composición es una respuesta coherente en un instante, no reserva de boletos.

```json
{
  "schema_version":1,
  "published_revision":3,
  "generated_at":"2026-12-16T18:00:00Z",
  "valid_until":"2026-12-16T18:00:30Z",
  "sections":[
    {"key":"HERO","layout":"CAROUSEL","capacity":3,"items":[{"organization_id":"org-uuid","event_id":"event-uuid","slug":"rock-fest-2027","position":1,"sponsored":true}]},
    {"key":"FEATURED","layout":"LARGE_CARDS","capacity":6,"items":[]},
    {"key":"UPCOMING","layout":"GRID","capacity":null,"items":[]}
  ],
  "excluded_event_refs":[{"organization_id":"org-uuid","event_id":"event-uuid"},{"organization_id":"org-uuid","event_id":"hidden-uuid"}]
}
```

`valid_until` no excede 30 s ni el siguiente inicio/fin de campaña relevante. No cachear composición pasada su vigencia. Ocultamientos son inmediatos en origen; propagación máxima objetivo 30 s en condiciones normales. Si el endpoint falla o vence la configuración, WEB no debe reconstruir la home ignorando exclusiones (podría revelar eventos ocultos); mostrar indisponibilidad temporal de la composición hasta recuperar respuesta válida. Contrato versionado; ningún secreto o monto, notas, usuario interno ni referencia de pago. WEB obtiene información pública de tarjeta desde APP. La UI pública y su despliegue se especificarán en otro repositorio.

## 7. API administrativa

Base `/api/v1`; cookie de sesión y CSRF para operaciones humanas; errores JSON `{code,message,request_id,field_errors}` sin trazas. `401` sin sesión, `403` sin permisos, `404` inexistente, `409` conflicto de revisión/negocio, `422` validación, `429` rate limit, `503` dependencia indisponible. Reutilizar HTTP semántico y no devolver 200 con error. Campos y rutas definitivos se fijan en OpenAPI del repositorio nuevo.

| Método/ruta | Contrato resumido |
|---|---|
| POST /auth/login | email,password; inicia desafío MFA, no sesión completa |
| POST /auth/mfa/verify | challenge_id,code; cookie de sesión y usuario |
| POST /auth/activate | token, password; inicia enrolamiento MFA |
| POST /auth/mfa/enroll/confirm | challenge_id,code; activa cuenta y devuelve códigos una sola vez |
| POST /auth/recovery/request | email; respuesta genérica |
| POST /auth/recovery/confirm | token y nueva contraseña; revoca sesiones; MFA sigue requerido |
| GET /auth/me | identidad, roles, permisos |
| GET /auth/csrf | obtiene token CSRF según configuración |
| POST /auth/logout | revoca sesión |
| GET /dashboard | indicadores con estado de fuentes |
| GET, POST /users | listado / invitación |
| GET, PATCH /users/{id} | detalle / cambio de datos y rol con revisión |
| POST /users/{id}/deactivate, /reactivate, /revoke-sessions | acciones auditadas |
| GET /organizations, /organizations/{id} | lectura mediante integración |
| GET /events, /events/{orgId}/{eventId} | lectura global mediante integración |
| GET /landing | borrador, publicado, revisiones y límites |
| PUT /landing/draft | reemplazo completo de posiciones con expected_revision |
| POST /landing/preview | composición simulada del borrador, sin persistencia |
| POST /landing/publish | expected_revision; retorna nueva versión publicada |
| GET /landing/versions | historial paginado |
| POST /landing/versions/{id}/restore | expected_revision; restaura como borrador |
| PUT /events/{orgId}/{eventId}/visibility | hidden,reason,expected_revision (0 para alta) |
| GET, POST /promotions | listado / alta |
| GET, PATCH /promotions/{id} | detalle / edición con expected_revision |
| POST /promotions/{id}/pause, /resume, /cancel | expected_revision y motivo |
| PUT /promotions/{id}/payment | estado, referencia, fecha, expected_revision; permiso especial |
| GET /audit-logs | lectura paginada y filtros |

Ejemplo PUT /landing/draft:

```json
{"expected_revision":2,"placements":[{"section":"HERO","organization_id":"org-uuid","event_id":"event-uuid","position":1}]}
```

Ejemplo POST /promotions:

```json
{"organization_id":"org-uuid","event_id":"event-uuid","tier":"PREMIUM","origin":"PAID","position":1,"starts_at":"2027-02-01T00:00:00-07:00","ends_at":"2027-02-08T00:00:00-07:00","amount":2500.00,"currency":"MXN","notes":"Acuerdo comercial"}
```

Alta PAID comienza PENDING y EDITORIAL EXEMPT. Rechazar posiciones fuera de capacidad, rangos inválidos, eventos ajenos a referencia o inexistentes, pago sin permiso y datos desconocidos sensibles. Códigos de dominio: REVISION_CONFLICT, LAST_PLATFORM_ADMIN, EVENT_NOT_FOUND, EVENT_INELIGIBLE, SLOT_CONFLICT, PROMOTION_OVERLAP, INVALID_PROMOTION_STATE, INVALID_PAYMENT_STATE, CAPACITY_EXCEEDED, APP_UNAVAILABLE, MFA_REQUIRED. Para mutaciones no idempotentes (alta de campañas/invitaciones/publicación), soportar Idempotency-Key por actor/operación y hash del cuerpo, persistido localmente; repetir devuelve el resultado original, clave con otro cuerpo 409. No depender de Redis como única garantía.

## 8. Persistencia en el esquema aforoadm

### 8.1 Directorio global gestionado por APP

Crear `aforoadm` dentro de `aforo_platform` en el servidor PostgreSQL actual. Se conservan las bases por empresa. APP escribe el directorio aun con el servicio HTTP de ADMIN apagado.

| Tabla | Campos principales | Correspondencia obligatoria |
|---|---|---|
| empresas | id UUID PK, name, slug UNIQUE, email, phone, status, datasource_key UNIQUE, created_at, updated_at, deleted_at | Mismo UUID que public.organizations. APP mantiene ambas filas y el estado de aprovisionamiento en la misma transacción de plataforma. |
| usuarios | id UUID PK, empresa_id FK, full_name, email normalizado UNIQUE global, phone, role, status, created_by, created_at, updated_at, deleted_at | Mismo UUID y valores comunes de users del tenant, incluido el administrador inicial y los invitados. |
| eventos | id UUID PK, empresa_id FK, slug normalizado UNIQUE global, title, event_date, event_timezone, sales_starts_at, sales_ends_at, status, banner_url, currency, updated_at, deleted_at | Mismo UUID, slug y campos comunes de events. UNIQUE (empresa_id,id). |
| operaciones_tenant | operation_id UUID PK, empresa_id, tipo, entidad_id, versión, clave idempotente, huella, estado, intentos, próximo intento, error saneado y fechas | Cola transaccional. Unicidad por empresa, operación y clave, y por tipo de entidad, UUID y versión. |
| conciliaciones_tenant | id UUID PK, empresa_id FK, inicio, fin, conteos por entidad, diferencias, resultado | Evidencia de la última verificación y antecedentes por empresa. |

Usuarios y eventos incluyen sync_status, versión y fecha de sincronización. `empresa_id` referencia empresas.id y corresponde a organization_id en la API. La pertenencia es inmutable. Validar creador de la misma empresa. El directorio cubre las cuentas de users. Los compradores independientes y los operadores de ADMIN (platform_users) siguen separados. Excluir contraseñas, hashes de autenticación, tokens y secretos del directorio y la cola. APP completa los campos privados obligatorios al insertar en el tenant.

### 8.2 Orden obligatorio de escritura

1. APP autoriza al actor y resuelve la empresa desde el contexto confiable. Asigna un UUID una sola vez. En una transacción de plataforma inserta primero en `aforoadm.usuarios` o `aforoadm.eventos` con sync_status=PENDING, reserva correo o slug y registra la operación. Confirmar antes de escribir en el tenant. Si falla, el tenant queda intacto.
2. Insertar en la base de la empresa con ese UUID explícito, versión y valores comunes. Confirmar fila y recibo de operación juntos. Una repetición verifica titular y contenido. Una colisión ajena devuelve conflicto y nunca sobrescribe.
3. Tras confirmar el tenant, actualizar el índice de enrutamiento y marcar fila y operación APPLIED en una transacción central. Solo entonces informar éxito definitivo, emitir invitaciones y habilitar resolución según estado de negocio. Excluir altas pendientes del catálogo y del acceso.
4. Si falla el tenant, conservar reserva y operación. Si falla el último paso, recuperar por recibo sin repetir efectos. Misma clave y solicitud devuelve el mismo UUID y estado actual, otro contenido con esa clave devuelve 409. Al agotar reintentos marcar FAILED, alertar y reparar con auditoría. Nunca liberar reservas por timeout.
5. Aplicar el mismo orden a cambios de perfil, correo, rol, estado, slug, publicación, cancelación y baja lógica. Serializar versiones por entidad y conservar la última aplicada hasta confirmar el cambio. Reservar la nueva clave antes de soltar la anterior. Suspensión y baja bloquean acceso o visibilidad desde el inicio y revocan sesiones afectadas. Conservar slugs de eventos eliminados.

APP mantiene public.user_email_index y public.event_slug_registry como índices de resolución por datasource_key y UUID. Comprobar titularidad en cada cambio. No replicar órdenes, cobros, boletos, asientos ni existencias. Registrar por empresa pendientes, fallos y última conciliación para soporte autorizado. Limitar el acceso al diagnóstico a soporte de plataforma autorizado y auditar cada reparación.

### 8.3 Tablas administradas por ADMIN

Nombres propuestos; UUID internos, timestamptz UTC, numeric(14,2) para importes. Campos de creación, modificación y revisión donde corresponda. No FK cruzando bases; referencias externas compuestas. Usar Flyway y ddl-auto validate.

| Tabla | Campos/constraints principales |
|---|---|
| platform_users | id, email_normalized UNIQUE, full_name, password_hash, status, revision |
| roles / permissions / role_permissions / user_roles | catálogos y asociaciones FK locales; roles iniciales seed |
| user_mfa | user_id, encrypted_secret, enabled_at; llave fuera de BD |
| recovery_codes | user_id, code_hash, used_at |
| auth_tokens | token_hash UNIQUE, purpose, user_id, expires_at, consumed_at |
| auth_sessions (o Spring Session JDBC) | sesión, expiración, principal; revocación efectiva |
| landing_sections | key UNIQUE, capacity, layout, display_order |
| landing_drafts | singleton, revision, updated_by |
| landing_draft_placements | draft_id, org_id, event_id, section, position; UNIQUE por evento y por sección/posición |
| landing_versions | id, version UNIQUE, immutable snapshot JSONB, published_by, published_at |
| landing_state | singleton, published_version_id FK |
| event_visibility_overrides | org_id,event_id PK, hidden,reason,revision,actor,updated_at |
| promotions | id,org_id,event_id,tier,origin,position,starts_at,ends_at,amount,currency,payment_status,operational_status,revision,notes |
| promotion_payment_records | promotion_id, estado, referencia, fecha, actor, created_at; append-only |
| platform_audit_logs | id,actor_id,action,entity_type,entity_id,before_json,after_json,request_id,created_at |
| idempotency_records | actor,operation,key UNIQUE compuesto,request_hash,result,expires_at |

Checks: starts_at < ends_at; amount >=0; position >0; monedas admitidas; coherencia PAID/EDITORIAL. Índices de campañas por estado/periodo y referencia; auditoría por fecha/actor; usuarios por correo. Usar bloqueo transaccional de fila singleton editorial al comprobar solapamientos/capacidad y publicar, además de revisión optimista. Todas las operaciones que alteran el último administrador se serializan con bloqueo de ámbito IAM. Los eventos externos no se eliminan en cascada; referencias históricas quedan auditables.

## 9. UX y navegación

Shell con menú lateral: Dashboard, Organizaciones, Eventos, Landing, Promociones, Usuarios internos, Auditoría. Ocultar módulos sin permiso; layout responsive; formularios con validaciones, errores accionables, indicadores de carga y estados vacíos. Tablas con paginación servidor, filtros, orden estable. Drag and drop accesible con alternativa teclado/botones. Vista previa de landing no usa HTML arbitrario ni scripts de usuario; escapar texto, validar URL https de imágenes y no realizar proxy remoto inseguro. Indicar claramente borrador/publicado y campañas con exposición efectiva vs estado contractual.

## 10. Requisitos no funcionales

- Aislamiento de identidades, TLS, CORS restrictivo, CSRF, CSP, rate limiting, cifrado de secretos, logs saneados, backups restaurables y mínimos privilegios SQL.
- Health/readiness diferenciados; métricas de latencia, fallos de APP, cache, errores de auth y publicación. No exponer Actuator sensible públicamente.
- Objetivos iniciales a validar con pruebas: p95 local <=500 ms en lecturas internas sin dependencia; composición <=2 s con APP saludable; timeout integración <=3 s por llamada, presupuesto total acotado; propagación editorial <=30 s. No garantías medidas todavía.
- UTC en persistencia, ISO 8601 en API, MXN decimal sin float en cálculos; idioma español inicial; navegación por teclado y contraste accesible.
- Configuración por entorno y secretos fuera de Git. No agregar microservicios ni acceso directo a tenants para optimizar prematuramente.

## 11. Criterios de aceptación / matriz QA

| ID | Escenario | Resultado esperado |
|---|---|---|
| CP-ADMIN-01 | Login correcto sin MFA | Acceso privado denegado hasta MFA |
| CP-ADMIN-02 | TOTP válido / reutilizado | Sesión válida / rechazo de replay |
| CP-ADMIN-03 | Token APP o comprador | 401/403 sin acceso global |
| CP-ADMIN-04 | AUDITOR intenta mutar | 403 y sin cambios |
| CP-ADMIN-05 | CONTENT_MANAGER registra pago | 403 |
| CP-ADMIN-06 | Desactivar último administrador (incluida carrera) | 409; queda administrador activo |
| CP-ADMIN-07 | Revocar sesión o cambiar rol | Sesión anterior inválida |
| CP-ADMIN-08 | Mutación sin CSRF | Rechazo |
| CP-ADMIN-09 | Consultar eventos de dos organizaciones | Datos globales correctos, sin credenciales tenant |
| CP-ADMIN-10 | APP caído | 503 o lectura marcada stale; no confundir con vacío |
| CP-ADMIN-11 | Tarjeta de evento | URL por slug vigente, no por ID |
| CP-ADMIN-12 | Arrastrar, mover y ordenar | Orden persistido al guardar |
| CP-ADMIN-13 | Reordenar con teclado/botones | Resultado equivalente |
| CP-ADMIN-14 | Guardar borrador | Publicado permanece intacto |
| CP-ADMIN-15 | Dos editores misma revisión | Segundo 409, sin sobrescritura |
| CP-ADMIN-16 | Publicar borrador válido | Nueva versión y puntero atómicos |
| CP-ADMIN-17 | Publicar evento inelegible | Rechazo sin cambios |
| CP-ADMIN-18 | Restaurar versión | Nuevo borrador; historial intacto |
| CP-ADMIN-19 | Ocultar evento promocionado | Excluido de toda home; APP intacta |
| CP-ADMIN-20 | Rehabilitar evento no elegible | Sigue excluido |
| CP-ADMIN-21 | Campaña PAID sin pago | No recibe exposición |
| CP-ADMIN-22 | Campaña editorial | Exposición válida sin etiqueta patrocinado |
| CP-ADMIN-23 | Inicio exacto / fin exacto | Activa / finalizada |
| CP-ADMIN-24 | Solapamiento de posición o evento | 409, incluso concurrente |
| CP-ADMIN-25 | Pausar, reanudar, cancelar | Recalcula exposición; no revive cancelada |
| CP-ADMIN-26 | Campaña y posición manual mismo evento | Una aparición, prioridad campaña |
| CP-ADMIN-27 | Evento deja de ser elegible | Excluido aunque campaña esté pagada |
| CP-ADMIN-28 | Fin de campaña | Regresa a editorial u orgánico |
| CP-ADMIN-29 | Consulta composición sin scope | 401/403 |
| CP-ADMIN-30 | Composición válida | Sin notas, importe, usuarios ni secretos |
| CP-ADMIN-31 | Configuración vencida o caída | No servir composición indefinida ni ignorar ocultamientos |
| CP-ADMIN-32 | Reintento de alta con misma clave | Sin duplicados; otro cuerpo 409 |
| CP-ADMIN-33 | Auditoría | Actor, acción, fecha y diferencias saneadas |
| CP-ADMIN-34 | Migración base nueva y existente | Esquema consistente, sin pérdida de datos |
| CP-ADMIN-35 | Paginación orgánica con exclusiones (contrato WEB/APP) | Sin duplicados, totales correctos |
| CP-ADMIN-36 | Recuperación de contraseña | Token único/expirable, revocación, MFA permanece |
| CP-ADMIN-37 | Alta de administrador, invitado y evento en dos empresas | Commit central previo, mismos UUID y campos comunes, solo en el tenant correcto |
| CP-ADMIN-38 | Empresas compiten por correo o slug | Una reserva, conflicto 409 y cero escrituras en el tenant perdedor |
| CP-ADMIN-39 | Caídas antes y después de cada commit | Recuperación con mismo UUID y un solo efecto |
| CP-ADMIN-40 | Cambio de slug, baja y suspensión con reintentos desordenados | Índices coherentes y sin restaurar acceso revocado |
| CP-ADMIN-41 | Importar dos veces y provocar colisiones | Identidades preservadas y corte bloqueado ante diferencias |
| CP-ADMIN-42 | Permisos cruzados | ADMIN sin acceso a secretos ni tenants, APP sin acceso a IAM interno ni campañas |

## 12. Decisiones pendientes y definición de terminado

Confirmar infraestructura de identidad M2M, canal de invitaciones/recuperación, política de retención y backups, DNS/TLS y campos reales de APP. Las capacidades 3/6/10, TTL, roles adicionales y estados de promoción son decisiones propuestas para MVP. Analítica de impresiones/clics y atribución de órdenes, autocontratación, módulos de operación de empresa y facturación publicitaria quedan para contratos posteriores. No implementar landing WEB aquí.

Terminado significa: aplicaciones y migraciones reproducibles, OpenAPI actualizado, pruebas unitarias/integración/E2E de seguridad y composición pasando, integración real APP verificada en entorno no productivo, contrato de consumo WEB probado con cliente de prueba, documentación de operación y sin credenciales en repositorio. Si APP no tiene endpoints acordados, entregar modo local con stub explícito y registrar bloqueo; no declarar integración productiva terminada. Exigir también migración conciliada y pruebas del flujo central primero con dos bases tenant de prueba.
