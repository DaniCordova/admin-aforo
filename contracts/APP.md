# Dependencias para Aforo

El adaptador real solicita OAuth2 client_credentials con autenticación Basic y scope platform.catalog.read. Requiere audiencia acordada con el emisor. Contratos propuestos bajo /api/v1/internal/platform de APP:

- GET /organizations y GET /events reciben page desde cero, size hasta 100, q y filtros. El detalle de empresa usa organization_id. Respuesta PageResponse con content, total_elements, total_pages, page y size.
- POST /events/resolve recibe {"refs":[{"organization_id":"UUID","event_id":"UUID"}]} y devuelve {"content":[...]} con una fila por referencia, incluyendo las ausentes con status NOT_FOUND y eligible false. Toda respuesta debe conservar ambas claves. Un problema de infraestructura debe devolver 503. Para cada evento elegible se requiere slug actual.
- APP controla las altas en aforoadm y la réplica al tenant según el contrato 8.1 y 8.2. Implementar la migración de directorio en la serie platform de Aforo y los recibos en tenant. Las migraciones V1–V3 de ADMIN pertenecen a otro historial. Validar CP-ADMIN-37 a 42 antes del corte.

El servidor WEB consulta la composición con un JWT exclusivo, revalida elegibilidad y pide al catálogo de APP excluir cada par antes del conteo y del límite. Construir enlaces desde https://aforo.com.mx/eventos/ y un único segmento slug codificado. No incluir tokens en Angular. Descartar la respuesta al alcanzar valid_until. Para verificar expired.json usar un reloj posterior a 2027-01-01T00:00:30Z.
