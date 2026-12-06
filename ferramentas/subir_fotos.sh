#!/bin/sh
# Sobe as fotos do catálogo para o bucket PÚBLICO de fotos (ex.: Cloudflare R2 com domínio próprio).
# NÃO use o bucket privado das fotos do "Eu fiz!": aquele nunca é público.
#
# Uso (credenciais por variável de ambiente, nunca no comando nem no código):
#   export AWS_ACCESS_KEY_ID=...  AWS_SECRET_ACCESS_KEY=...
#   sh ferramentas/subir_fotos.sh https://ID-DA-CONTA.r2.cloudflarestorage.com sabores-catalogo-fotos
#
# Depois, no front: globalThis.__SM_FOTOS_BASE = "https://fotos.seudominio.com.br"
set -eu
ENDPOINT="$1"
BUCKET="$2"
PASTA="$(dirname "$0")/../fotos-receitas"
aws s3 sync "$PASTA/receitas" "s3://$BUCKET/receitas" \
  --endpoint-url "$ENDPOINT" \
  --exclude "*" --include "*.webp" \
  --content-type image/webp \
  --cache-control "public, max-age=86400"
echo "Fotos enviadas para s3://$BUCKET/receitas"
