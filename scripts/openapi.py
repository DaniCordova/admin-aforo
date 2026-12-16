"""Normalize Springdoc's Java property names and expand constrained routes."""
from pathlib import Path
import copy
import json
import re

root = Path(__file__).resolve().parents[1]
spec = json.loads((root / 'backend/target/admin.openapi.json').read_text(encoding='utf8'))
spec['info'] = dict(title='Aforo Admin', version='1.1.0')
spec['servers'] = [{'url': '/'}]
spec['components']['securitySchemes'] = {
    'session': {'type': 'apiKey', 'in': 'cookie', 'name': 'AFOROADM'},
    'service': {'type': 'http', 'scheme': 'bearer', 'bearerFormat': 'JWT'},
}
spec['security'] = [{'session': []}]
for schema in spec['components']['schemas'].values():
    if 'properties' in schema:
        schema['properties'] = {
            re.sub('([A-Z])', r'_\1', name).lower(): prop
            for name, prop in schema['properties'].items()
        }
paths = spec['paths']
for pattern, field, options in [
    ('{kind}', 'kind', ['organizations', 'events']),
    ('promotions/{id}/{action}', 'action', ['pause', 'resume', 'cancel']),
    ('users/{id}/{action}', 'action', ['deactivate', 'reactivate', 'revoke-sessions']),
]:
    base = '/api/v1/' + pattern
    template = paths.pop(base)
    for option in options:
        item = copy.deepcopy(template)
        paths[base.replace('{' + field + '}', option)] = item
        for op in item.values():
            op['operationId'] += '_' + option.replace('-', '_')
            op['parameters'] = [p for p in op['parameters'] if p['name'] not in (field, 'params')]
            if field == 'kind':
                for key in ['q', 'organization_id', 'status', 'city', 'eligible', 'category_name', 'publication_status']:
                    op['parameters'].append({'in': 'query', 'name': key, 'schema': {'type': 'string'}})
for path, item in paths.items():
    for method, op in item.items():
        if '/internal/' in path:
            op['security'] = [{'service': []}]
            op['description'] = 'JWT con audiencia ADMIN y scope landing.read'
        if '/auth/' in path and not path.endswith(('/me', '/logout')):
            op['security'] = []
        if method != 'get':
            headers = ['X-CSRF-TOKEN']
            if method == 'post' and path in ['/api/v1/users','/api/v1/promotions','/api/v1/landing/publish']:
                headers.append('Idempotency-Key')
            for name in headers:
                op.setdefault('parameters', []).append({'in':'header','name':name,'required':True,'schema':{'type':'string'}})
        for code, msg in [('401','Sesión o credencial inválida'), ('403','Permiso o CSRF inválido'),
                          ('409','Conflicto de revisión o negocio'),('422','Validación'),
                          ('429','Límite de intentos'),('503','Dependencia no disponible')]:
            op['responses'][code] = {'description': msg}
ids = [op['operationId'] for item in paths.values() for op in item.values()]
assert len(set(ids)) == len(ids)
assert 'expected_revision' in spec['components']['schemas']['Draft']['properties']
(root / 'contracts/admin.openapi.json').write_text(json.dumps(spec, indent=2, ensure_ascii=False)+'\n', encoding='utf8')
