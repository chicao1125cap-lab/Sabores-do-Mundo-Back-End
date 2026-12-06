// Extrai do HTML do artifact (em português) tudo o que o catálogo precisa: receitas, ingredientes,
// categorias, culinárias e países. Uso: node extrair_do_artifact.cjs sabores-do-mundo-v42.html saida.json
// O HTML é um arquivo nosso (o artifact); os trechos são avaliados só para ler os arrays de dados.
const fs = require('fs');
const [arquivo, saida] = process.argv.slice(2);
if (!arquivo || !saida) {
  console.error('uso: node extrair_do_artifact.cjs <artifact.html> <saida.json>');
  process.exit(1);
}
const s = fs.readFileSync(arquivo, 'utf8');
globalThis.__SM_EN = false;

function trecho(inicio, fim) {
  const a = s.indexOf(inicio);
  const b = s.indexOf(fim, a);
  if (a < 0 || b < 0) throw new Error('não achei ' + inicio);
  return s.slice(a + inicio.indexOf('['), b + 1);
}

const receitas = eval(trecho(',to=[{id:`br-feijoada`', '],no={version:3'));
const ingredientes = eval(trecho(',eo=[{id:`feijao-preto`', '],to=[{id:`br-feijoada`'));
const iCat = s.indexOf('Qa=[{id:`pratos-principais`');
const categorias = eval(s.slice(iCat + 3, s.indexOf('}],$a=[', iCat) + 2));
const culinarias = eval(trecho('$a=[{country:`BR`', '],eo=[{id:`feijao-preto`'));
const iPais = s.indexOf('io=JSON.parse(`');
const paises = JSON.parse(s.slice(iPais + 'io=JSON.parse(`'.length, s.indexOf('`)', iPais)));

fs.writeFileSync(saida, JSON.stringify({ receitas, ingredientes, categorias, culinarias, paises }));
console.log('receitas', receitas.length, 'ingredientes', ingredientes.length, 'categorias', categorias.length,
  'culinarias', culinarias.length, 'paises', paises.length);
