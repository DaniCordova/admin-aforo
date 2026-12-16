# Directorio y pruebas

La aplicación ADMIN solo ejecuta backend/src/main/resources/db/migration. Las definiciones de contracts/app son artefactos de referencia para el equipo de Aforo. Su validación SQL aislada usa una organización mínima y tablas simplificadas de usuarios y eventos en dos bases temporales. No demuestra que el backend Aforo coordine los commits, el envío de correos, la compensación o la reanudación.

Separar estos historiales evita que arrancar el panel modifique el enrutamiento de login, slugs o las bases operativas de Aforo. APP deberá confirmar los UUID asignados externamente y conservar los índices de resolución. La restricción de versión pendiente admite solo una operación sin aplicar por entidad. El escritor debe conservar los valores aplicados en el tenant hasta confirmar la versión central siguiente y no aceptar otra edición mientras exista un pendiente.
