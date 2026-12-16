# Ejecución de Admin-Aforo 1.1

Verificación local del 16 de diciembre de 2026. Se generaron el backend, el panel, las migraciones propias, contratos, ejemplos, imágenes y una propuesta de CI. No se desplegó el servicio ni se modificaron las bases existentes. Consultar el [README](../README.md) para repetir la verificación.

## Evidencia

| Comprobación | Resultado local |
|---|---|
| Java 25.0.2, Maven 3.9.15, Spring Boot 3.5.16 | `mvn -B -Dadmin.e2e=true verify` terminó con BUILD SUCCESS. Seis métodos JUnit sin fallos ni omisiones. |
| AdminTest.workflow | Alta por invitación simulada, MFA real, sesión y replay, último administrador, dos escrituras simultáneas sobre la misma revisión (200 y 409), publicación, campaña idempotente, conflicto, pago, visibilidad y denegación por permisos. |
| AdminTest.machineIdentity | Emisor OIDC de prueba con claves RSA efímeras, validación de audiencia, scope y separación de rutas humanas. |
| AdminTest.protectedRoutes | Sin sesión, sin CSRF y sin identidad de servicio. |
| ProvisionTest | Bootstrap sin servidor HTTP en PostgreSQL 16 con permisos de migración y ejecución separados. Se simula fallo SMTP, se verifica que la invitación persiste y un segundo bootstrap queda bloqueado. |
| DirectoryTest | SQL de referencia con una plataforma y dos bases tenant en un contenedor PostgreSQL. Reserva de UUID, correo y slug, rechazo de colisiones y repetición de recibo. Es un ensayo SQL con tablas operativas mínimas. |
| RulesTest | Inicio inclusivo, fin exclusivo, pago pendiente, pausa y cancelación. |
| Angular 21.2 | Build con Node 22.18 y npm 10.9.3, también en imagen con Node 24. Advertencia de optimización CommonJS de qrcode. |
| Chromium y Playwright | Una prueba aprobada. Bundle Angular conectado por Playwright al servidor Spring Boot con PostgreSQL y Redis efímeros. Activación de editor con TOTP, menú restringido, guardado, vista previa en ancho móvil y logout. |
| Docker | Validación de Compose y construcción de aforo-admin-ui:local y aforo-admin-api:local. Sin despliegue. |

## Límites y decisiones

- El backend de Aforo no expone aún las tres operaciones globales requeridas. Los eventos de las pruebas proceden del adaptador simulado. La integración HTTP, las exclusiones orgánicas y la propagación efectiva hasta WEB siguen pendientes.
- Las cinco tablas centrales y el recibo están en [contracts/app](../contracts/app) para que el proveedor los incorpore a sus propias series Flyway. ADMIN solo migra sus tablas. Faltan los escritores de APP, importación, conciliación, pruebas de recuperación y corte con datos reales. Los controles SQL aislados no cubren CP-ADMIN-37 a 42 completos.
- Se utilizó Spring JDBC con SQL explícito. La interfaz usa componentes standalone, formularios de plantilla y fetch de mismo origen. Falta separar fachadas por módulo, completar filtros y vistas de detalle, paginación del historial, pruebas de drag and drop y revisión integral de accesibilidad. La zona de las campañas se fijó en America/Mazatlan.
- Los contratos de la API administrativa se regeneran con `python scripts/openapi.py` después de verify. El esquema de algunas respuestas dinámicas es genérico. Los seis ejemplos WEB requieren validación con el consumidor real.
- La suite agrupa varios escenarios por prueba. No certifica los 42 casos individuales, todas las carreras, recuperación completa, caídas de red, rotaciones, p95, backups ni hardening. Pendientes implementación de métricas de negocio, escaneos, prueba de la CI en remoto, proveedor SMTP y configuración OIDC de despliegue. No autorizar producción con el stub.
