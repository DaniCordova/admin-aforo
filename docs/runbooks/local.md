# Operación local

## Verificación aislada

Desde la raíz en PowerShell con JDK 25, Node 22.18 o 24 y Docker para Linux activos, ejecutar los comandos del README. Testcontainers abre bases temporales y Redis sin usar la configuración de la instalación de APP. Playwright lanza Chromium contra Spring Boot en un puerto aleatorio. Usa el bundle compilado y una invitación de prueba interceptada en memoria. No requiere usuarios precargados.

## Arranque persistente en el entorno de desarrollo

1. El propietario PostgreSQL debe crear los roles LOGIN sin privilegios elevados `aforo_admin_migrator` y `aforo_admin_runtime` con contraseñas diferentes por canal seguro. Confirmar que ambos tienen CONNECT solo donde corresponde. Revisar permisos heredados de PUBLIC. Aplicar [provision.sql](../../scripts/provision.sql) como propietario en la base de desarrollo aforo_platform, puerto 5433. El script crea el esquema y autoriza las tablas futuras del migrador ADMIN. Nunca asignar a ADMIN privilegios sobre las tablas del directorio ni sobre las bases tenant.
2. Copiar .env.example a .env en la raíz y rellenar las contraseñas.

3. Cargar las variables en la terminal del backend. El formato esperado es CLAVE=valor sin comillas. El puerto de Redis de desarrollo es 6380. El servicio Mailpit recibe correo en 1026 y lo muestra únicamente en la interfaz local 8026.

```powershell
Get-Content .env | ForEach-Object {
  if ($_ -match '^([A-Z_]+)=(.+)$') {
    [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
  }
}
docker compose -f docker/compose.yml up -d --wait
Set-Location backend
.\mvnw.cmd -B package -DskipTests
```

4. Para un esquema nuevo las migraciones de ADMIN empiezan en V1. Si el directorio APP ya existe y no hay historial de ADMIN, revisar objetos y respaldos. Ejecutar baseline explícito de Flyway a versión 0 sobre aforoadm con tabla flyway_admin_history. No usar baseline automático ni clean. Si hay historial existente verificar checksums antes del despliegue.
5. Solo en la primera instalación crear la invitación de propietario en modo no web. Ejecutar Java 25. Para HTTPS real quitar el perfil local, configurar SMTP y autenticación de servicio, y proteger el acceso a las credenciales de migración.

```powershell
$env:OWNER_EMAIL = Read-Host 'Correo de propietario autorizado'
$env:OWNER_NAME = Read-Host 'Nombre del propietario'
java -jar target/admin-0.1.0.jar --spring.profiles.active=local,bootstrap-owner --spring.main.web-application-type=none
java -jar target/admin-0.1.0.jar --spring.profiles.active=local
```

6. En otra terminal desde la raíz ejecutar `Set-Location frontend`, `npm.cmd ci` y `npm.cmd start`. Abrir http://localhost:4300 y el enlace de la invitación en http://localhost:8026. Definir una contraseña de 8 a 200 caracteres con mayúscula, minúscula, número y símbolo. En adelante entrar con correo y contraseña. El enlace lleva el token en el fragmento para mantenerlo fuera de los logs del servidor. Abrir directamente el enlace en una sesión sin autenticar.
7. Revisar http://localhost:8082/actuator/health/readiness. Si hay MAIL_FAILED, verificar SMTP y solicitar un nuevo enlace desde recuperación. Con la cuenta aún invitada, ese flujo reemplaza el enlace de activación. Mantener relojes sincronizados. La sesión dura 30 minutos de inactividad y 12 horas como máximo.
8. Detener las terminales con Ctrl+C y ejecutar `docker compose -f docker/compose.yml stop` desde la raíz. No borrar los volúmenes de la plataforma.

## Salida a producción pendiente

- Usar conexiones TLS, proxy con límites por cliente y host permitido, nombre de servicio backend en la red de Nginx y terminación HTTPS. La imagen web escucha en 8080. Las rutas internas de WEB requieren otro ingreso privado. Limitar el acceso a health y al documento OpenAPI. El perfil local solo escucha en loopback.
- Configurar un emisor con descubrimiento OIDC, audiencia de ADMIN y scope landing.read. El cliente para APP usa otras credenciales y platform.catalog.read. Validar contra los proveedores reales. El catálogo simulado solo se admite en test o local.
- Coordinar respaldos cifrados y restauración conjunta de plataforma y tenants. Probar en aislamiento primero. Conciliar estados antes de reabrir escrituras. No ejecutar rollback destructivo de migraciones.
- Si se pierde el acceso del último propietario, usar el flujo de recuperación por correo y registrar el incidente. Si el correo no está disponible, escalar al responsable de seguridad para un procedimiento de recuperación verificado y auditado. No hay endpoint de emergencia.
- Acordar retención de auditoría, política de purga de tokens y claves de idempotencia, monitoreo y pruebas de carga antes de habilitar producción.
