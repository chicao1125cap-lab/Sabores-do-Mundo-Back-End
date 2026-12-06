#!/bin/sh
# Roda uma vez, quando o volume do PostgreSQL do Compose ainda está vazio: cria os usuários dono e app.
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -v senha_dono="'$SENHA_DONO'" -v senha_app="'$SENHA_APP'" -f /sql/usuarios.sql
