# Persistencia y límites

El backend usa Spring JDBC y transacciones explícitas de PostgreSQL. No hay entidades ORM que Hibernate deba migrar. Flyway crea únicamente las tablas de ADMIN en aforoadm. El rol de ejecución no debe ser dueño del esquema. El propietario de plataforma gestiona las autorizaciones sobre los objetos que crea APP.

Las mutaciones de landing, visibilidad y campañas se serializan mediante la fila de landing_state. Su contador epoch permite rechazar composiciones intercaladas con escrituras. Las revisiones protegen formularios ya abiertos. Un bloqueo consultivo de transacción serializa los cambios de usuarios internos. Las operaciones de APP se resuelven fuera del bloqueo editorial.

La simulación usa UUID deterministas. Usar una base de desarrollo separada para evitar publicar referencias simuladas en el entorno real. La integración HTTP requiere implementar en Aforo las operaciones del apartado 6.0 del setup. Los servicios de correo y de identidad externos son configuración de despliegue.
