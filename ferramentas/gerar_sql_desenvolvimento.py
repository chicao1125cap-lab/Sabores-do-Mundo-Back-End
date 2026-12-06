"""Gera um .sql com o catálogo inteiro, para carregar num PostgreSQL de DESENVOLVIMENTO sem subir o Java.

Repete o SQL do ImportadorDoCatalogo (mesmas tabelas e colunas). Em produção, use o importador Java.
Uso:
    python3 ferramentas/gerar_sql_desenvolvimento.py catalogo > banco/04-catalogo-desenvolvimento.sql
    psql -d sabores -U sabores_app -f banco/04-catalogo-desenvolvimento.sql
"""
import json, glob, sys, subprocess, unicodedata, re
pasta = sys.argv[1]
FOTO = re.compile(r'receitas/[a-z0-9][a-z0-9-]{0,79}\.webp')
def q(v):
    if v is None: return 'NULL'
    if isinstance(v, bool): return 'true' if v else 'false'
    if isinstance(v, (int, float)): return str(v)
    return "'" + str(v).replace("'", "''") + "'"
def busca(t): return ''.join(c for c in unicodedata.normalize('NFD', t) if unicodedata.category(c) != 'Mn').lower()
L = ['BEGIN;']
paises = json.load(open(pasta + '/paises.json')); cats = json.load(open(pasta + '/categorias.json')); ings = json.load(open(pasta + '/ingredientes.json'))
tr = []
for p in paises:
    L.append(f"INSERT INTO pais (codigo, continente) VALUES ({q(p['code'])},{q(p['continent'])});"); tr += [('PAIS', p['code'], p['name'])]
for c in cats:
    L.append(f"INSERT INTO categoria (id, ordem) VALUES ({q(c['id'])},{c['order']});"); tr += [('CATEGORIA', c['id'], c['name'])]
for i in ings:
    L.append(f"INSERT INTO ingrediente (id, corredor) VALUES ({q(i['id'])},{q(i.get('aisle'))});"); tr += [('INGREDIENTE', i['id'], i['name'])]
n = 0; erros = []
for f in sorted(glob.glob(pasta + '/receitas/*.json')):
    d = json.load(open(f))
    for r in d['recipes']:
        if r.get('photo') is not None and not FOTO.fullmatch(r['photo']): erros.append(r['id'])
        L.append("INSERT INTO receita (id, pais_codigo, categoria_id, porcoes, preparo_min, cozimento_min, dificuldade, popularidade, exclusiva_assinante, foto_chave, ativa, catalogo_versao, criado_em, atualizado_em) VALUES (" +
                 ','.join(map(q, [r['id'], d['country'], r['category'], r['servings'], r['prepMinutes'], r['cookMinutes'], r['difficulty'], r.get('popularity', 0), r.get('exclusivaAssinante', False), r.get('photo')])) + ",true,1,now(),now());")
        for o, x in enumerate(r['ingredients']):
            L.append(f"INSERT INTO receita_ingrediente VALUES ({q(r['id'])},{o},{q(x['id'])});")
        tr += [('RECEITA', r['id'], r['name'])]; n += 1
for ent, eid, nomes in tr:
    for idi in ('pt', 'en'):
        L.append(f"INSERT INTO traducao VALUES ({q(ent)},{q(eid)},{q(idi)},{q(nomes[idi][:300])},{q(busca(nomes[idi]))});")
L.append('COMMIT;')
print('\n'.join(L))
print(f'-- receitas {n}, fotos inválidas {erros}', file=sys.stderr)
if erros: sys.exit(1)
