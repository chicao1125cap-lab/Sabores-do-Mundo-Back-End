-- Rodar UMA vez por banco, como superusuário, ANTES da primeira subida do back-end.
-- Cria dois usuários:
--   sabores_dono : dono das tabelas. Usado só pelo Flyway (migrações).
--   sabores_app  : usado pela aplicação. Lê e grava dados, mas não cria, altera nem apaga tabelas.
-- Se alguém invadir a API, não consegue destruir a estrutura nem reescrever o histórico.
--
-- Troque as senhas antes de rodar (psql -v senha_dono=... -v senha_app=...):
--   psql -U postgres -d sabores -v senha_dono="'troque-isto'" -v senha_app="'troque-isto-tambem'" -f db/usuarios.sql

-- Extensões pedem superusuário (ou o privilégio CREATE no banco); o V1 só confere se já existem.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE ROLE sabores_dono LOGIN PASSWORD :senha_dono;
CREATE ROLE sabores_app  LOGIN PASSWORD :senha_app;

GRANT CONNECT ON DATABASE sabores TO sabores_dono, sabores_app;
GRANT USAGE, CREATE ON SCHEMA public TO sabores_dono;
GRANT USAGE ON SCHEMA public TO sabores_app;

-- Travas de tempo da aplicação: uma consulta presa não segura conexões para sempre.
ALTER ROLE sabores_app SET statement_timeout = '15s';
ALTER ROLE sabores_app SET lock_timeout = '5s';
ALTER ROLE sabores_app SET idle_in_transaction_session_timeout = '60s';
-- As migrações podem demorar; esperam uma trava por no máximo 10 s.
ALTER ROLE sabores_dono SET statement_timeout = '0';
ALTER ROLE sabores_dono SET lock_timeout = '10s';

-- Tudo que o dono criar daqui em diante já nasce com as permissões certas para a aplicação.
ALTER DEFAULT PRIVILEGES FOR ROLE sabores_dono IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO sabores_app;
ALTER DEFAULT PRIVILEGES FOR ROLE sabores_dono IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO sabores_app;
ALTER DEFAULT PRIVILEGES FOR ROLE sabores_dono IN SCHEMA public
    GRANT EXECUTE ON FUNCTIONS TO sabores_app;
