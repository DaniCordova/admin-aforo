# Aforo Admin

Panel interno de Aforo con Spring Boot 3.5.16, Java 25, Angular 21.2, PostgreSQL y Redis. Incluye acceso por invitación con correo y contraseña, usuarios y permisos internos, catálogo de consulta, edición y publicación de landing, campañas, registro manual de pagos y auditoría.

**Estado de integración** — El perfil local usa un catálogo simulado. Las altas centrales y la réplica en los tenants requieren cambios en Aforo. Los scripts de contrato en `contracts/app` están separados de las migraciones que ejecuta ADMIN.

## Verificar sin tocar la instalación de Aforo

Con Docker activo, Java 25 y Node 22.18 o 24, ejecutar en PowerShell desde la raíz.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd run build
npx.cmd playwright install chromium
Set-Location ../backend
.\mvnw.cmd -B "-Dadmin.e2e=true" verify
```

El proceso crea contenedores de prueba desechables. Playwright necesita el bundle de Angular y se inicia desde Maven. Para verificar solo Java ejecutar `.\mvnw.cmd test`. Los resultados quedan en `backend/target/surefire-reports` y `backend/target/e2e.log`.

## Arrancar el panel

Seguir la [guía local y de operación](docs/runbooks/local.md) para crear los roles, configurar el esquema, levantar Redis y Mailpit e invitar al propietario. El panel escucha en [localhost:4300](http://localhost:4300) y la API en [localhost:8082](http://localhost:8082/actuator/health/readiness). No hay contraseña predeterminada.

## Referencias

- [Contrato](specs/01_CONTRACT.md) y [plan de implementación](specs/01_SETUP.md)
- [Resultados y pendientes](specs/01_RESULTADOS.md)
- [Integración con Aforo](contracts/APP.md) y [límites de la validación SQL](docs/adr/002-frontera-app.md)
- [API administrativa](contracts/admin.openapi.json) y [contrato de composición WEB](contracts/landing-composition.openapi.yaml)
