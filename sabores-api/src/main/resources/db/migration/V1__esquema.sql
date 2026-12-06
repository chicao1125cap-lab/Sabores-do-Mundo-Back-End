-- Sabores do Mundo: esquema inicial (um arquivo só, antes do primeiro deploy).
-- Depois do primeiro deploy: nunca editar este arquivo; cada mudança vira uma migração nova (V2, V3...).
-- Ordem: extensões -> funções compartilhadas -> tabelas por assunto (na ordem das dependências),
-- cada uma com seus índices logo abaixo.

-- ============================================================ extensões
CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- busca por trecho no catálogo ("fejoada" acha "feijoada")

-- ============================================================ funções compartilhadas
-- Idiomas aceitos. Usada pelos CHECKs de usuario, traducao e outbox_email: uma língua nova muda só aqui (numa V2).
CREATE FUNCTION sm_idioma_valido(idioma varchar) RETURNS boolean
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    AS $$ SELECT idioma IN ('pt', 'en') $$;

-- ============================================================ contas
CREATE TABLE usuario (
    id                  uuid          PRIMARY KEY,
    nome_cifrado        varchar(1024) NOT NULL,                 -- AES-256-GCM
    email_cifrado       varchar(1024) NOT NULL,                 -- AES-256-GCM
    email_indice        varchar(64)   NOT NULL,                 -- índice cego: HMAC-SHA256 do e-mail normalizado
    senha_hash          varchar(100)  NOT NULL,                 -- BCrypt
    papel               varchar(20)   NOT NULL DEFAULT 'USUARIO' CHECK (papel IN ('USUARIO', 'ADMIN')),
    idioma              varchar(5)    NOT NULL DEFAULT 'pt'      CHECK (sm_idioma_valido(idioma)),
    versao_token        integer       NOT NULL DEFAULT 0        CHECK (versao_token >= 0),
    email_confirmado_em timestamptz,
    anonimizado_em      timestamptz,
    criado_em           timestamptz   NOT NULL,
    atualizado_em       timestamptz   NOT NULL,
    versao              integer       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_usuario_email_indice ON usuario (email_indice);

CREATE TABLE token_renovacao (
    id            uuid        PRIMARY KEY,
    usuario_id    uuid        NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    familia_id    uuid        NOT NULL,                         -- reuso de um token revoga a família inteira
    hash          varchar(64) NOT NULL,                         -- SHA-256 do token; o token em si nunca é gravado
    versao_token  integer     NOT NULL,                         -- usuario.versao_token no momento da emissão
    expira_em     timestamptz NOT NULL,
    usado_em      timestamptz,
    revogado_em   timestamptz,
    criado_em     timestamptz NOT NULL
);
CREATE UNIQUE INDEX uq_token_renovacao_hash ON token_renovacao (hash);
CREATE INDEX ix_token_renovacao_usuario ON token_renovacao (usuario_id);
CREATE INDEX ix_token_renovacao_familia ON token_renovacao (familia_id);

CREATE TABLE link_email (
    id          uuid        PRIMARY KEY,
    usuario_id  uuid        NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    finalidade  varchar(20) NOT NULL CHECK (finalidade IN ('CONFIRMAR_EMAIL', 'REDEFINIR_SENHA')),
    hash        varchar(64) NOT NULL,                           -- uso único; só o hash fica no banco
    expira_em   timestamptz NOT NULL,
    usado_em    timestamptz,
    criado_em   timestamptz NOT NULL
);
CREATE UNIQUE INDEX uq_link_email_hash ON link_email (hash);
CREATE INDEX ix_link_email_usuario ON link_email (usuario_id);

CREATE TABLE consentimento (
    id                uuid        PRIMARY KEY,
    usuario_id        uuid        NOT NULL REFERENCES usuario (id),   -- histórico: sem cascade
    documento         varchar(20) NOT NULL CHECK (documento IN ('TERMOS', 'PRIVACIDADE')),
    versao_documento  varchar(20) NOT NULL,
    aceito_em         timestamptz NOT NULL
);
CREATE INDEX ix_consentimento_usuario ON consentimento (usuario_id);

-- E-mail por caixa de saída: gravado na MESMA transação do negócio; uma tarefa envia depois.
CREATE TABLE outbox_email (
    id               uuid          PRIMARY KEY,
    destino_cifrado  varchar(1024) NOT NULL,
    modelo           varchar(40)   NOT NULL CHECK (modelo IN ('CONFIRMAR_EMAIL', 'REDEFINIR_SENHA', 'CONTA_EXCLUIDA')),
    idioma           varchar(5)    NOT NULL CHECK (sm_idioma_valido(idioma)),
    dados_cifrados   varchar(2048) NOT NULL,                    -- JSON cifrado (leva o link de uso único)
    reservado_ate    timestamptz,
    tentativas       integer       NOT NULL DEFAULT 0 CHECK (tentativas >= 0),
    enviado_em       timestamptz,
    ultimo_erro      varchar(300),
    criado_em        timestamptz   NOT NULL
);
CREATE INDEX ix_outbox_pendente ON outbox_email (criado_em) WHERE enviado_em IS NULL;

-- ============================================================ catálogo (importado do Git; o JSON é a fonte da verdade)
-- Desvio consciente da skill: os ids do catálogo são os slugs do JSON (br-feijoada), não uuid,
-- para os dados dos usuários continuarem apontando para a mesma receita a cada importação.
CREATE TABLE pais (
    codigo      varchar(2)  PRIMARY KEY,
    continente  varchar(20) NOT NULL
);

CREATE TABLE categoria (
    id     varchar(60) PRIMARY KEY,
    ordem  integer     NOT NULL DEFAULT 0
);

CREATE TABLE ingrediente (
    id        varchar(80) PRIMARY KEY,
    corredor  varchar(30)                                   -- agrupa a lista de compras e a geladeira
);

CREATE TABLE receita (
    id                   varchar(80) PRIMARY KEY,
    pais_codigo          varchar(2)  NOT NULL REFERENCES pais (codigo),
    categoria_id         varchar(60) NOT NULL REFERENCES categoria (id),
    porcoes              integer     NOT NULL CHECK (porcoes > 0),
    preparo_min          integer     NOT NULL CHECK (preparo_min >= 0),
    cozimento_min        integer     NOT NULL CHECK (cozimento_min >= 0),
    dificuldade          varchar(10) NOT NULL CHECK (dificuldade IN ('EASY', 'MEDIUM', 'HARD')),
    popularidade         integer     NOT NULL DEFAULT 0,
    exclusiva_assinante  boolean     NOT NULL DEFAULT false,
    -- Caminho da foto no bucket PÚBLICO de fotos do catálogo (separado do bucket privado do "Eu fiz!").
    -- Nunca uma URL inteira: o endereço do servidor de fotos é configuração do front. Sem foto = NULL.
    foto_chave           varchar(120) CHECK (foto_chave ~ '^receitas/[a-z0-9][a-z0-9-]{0,79}\.webp$'),
    ativa                boolean     NOT NULL DEFAULT true,  -- receita que saiu do JSON fica inativa, nunca apagada
    catalogo_versao      integer     NOT NULL,
    criado_em            timestamptz NOT NULL,
    atualizado_em        timestamptz NOT NULL
);
CREATE INDEX ix_receita_pais ON receita (pais_codigo);
CREATE INDEX ix_receita_categoria ON receita (categoria_id);

CREATE TABLE receita_ingrediente (
    receita_id      varchar(80) NOT NULL REFERENCES receita (id) ON DELETE CASCADE,
    ordem           integer     NOT NULL CHECK (ordem >= 0),
    ingrediente_id  varchar(80) NOT NULL REFERENCES ingrediente (id),
    PRIMARY KEY (receita_id, ordem)                           -- o mesmo ingrediente pode aparecer duas vezes
);
CREATE INDEX ix_receita_ingrediente_ingrediente ON receita_ingrediente (ingrediente_id);

-- Nomes em cada língua (pais, categoria, ingrediente, receita). O texto completo vai no pacote.
CREATE TABLE traducao (
    entidade     varchar(20)  NOT NULL CHECK (entidade IN ('PAIS', 'CATEGORIA', 'INGREDIENTE', 'RECEITA')),
    entidade_id  varchar(80)  NOT NULL,
    idioma       varchar(5)   NOT NULL CHECK (sm_idioma_valido(idioma)),
    nome         varchar(300) NOT NULL,
    busca_texto  text         NOT NULL,                      -- minúsculas e sem acento
    PRIMARY KEY (entidade, entidade_id, idioma)
);
CREATE INDEX ix_traducao_busca ON traducao USING gin (busca_texto gin_trgm_ops);

-- O pacote que o app baixa: o catálogo inteiro de uma língua, em JSON compactado (gzip), com o hash como ETag.
CREATE TABLE catalogo_pacote (
    versao          integer     NOT NULL CHECK (versao > 0),
    idioma          varchar(5)  NOT NULL CHECK (sm_idioma_valido(idioma)),
    hash            varchar(64) NOT NULL,
    conteudo_gz     bytea       NOT NULL,
    total_receitas  integer     NOT NULL CHECK (total_receitas >= 0),
    gerado_em       timestamptz NOT NULL,
    PRIMARY KEY (versao, idioma)
);

-- ============================================================ assinaturas
CREATE TABLE plano (
    id       varchar(30)   PRIMARY KEY,
    periodo  varchar(10)   NOT NULL CHECK (periodo IN ('MENSAL', 'ANUAL')),
    preco    numeric(10,2) NOT NULL CHECK (preco > 0),
    moeda    varchar(3)    NOT NULL CHECK (moeda IN ('BRL', 'USD')),
    ativo    boolean       NOT NULL DEFAULT true
);

CREATE TABLE assinatura (
    id             uuid          PRIMARY KEY,
    usuario_id     uuid          NOT NULL REFERENCES usuario (id),     -- histórico de cliente: sem cascade
    plano_id       varchar(30)   NOT NULL REFERENCES plano (id),
    canal          varchar(10)   NOT NULL CHECK (canal IN ('WEB', 'PLAY', 'DEMO')),
    provedor       varchar(30)   NOT NULL,
    id_externo     varchar(200)  NOT NULL,
    situacao       varchar(12)   NOT NULL CHECK (situacao IN ('PENDENTE', 'TESTE', 'ATIVA', 'CANCELADA', 'EXPIRADA')),
    valida_ate     timestamptz,
    valor_cobrado  numeric(10,2) NOT NULL CHECK (valor_cobrado >= 0),  -- gravado no momento da compra
    criado_em      timestamptz   NOT NULL,
    atualizado_em  timestamptz   NOT NULL,
    versao         integer       NOT NULL DEFAULT 0,
    UNIQUE (provedor, id_externo)
);
CREATE INDEX ix_assinatura_usuario ON assinatura (usuario_id);
-- No máximo uma assinatura em andamento por pessoa: o duplo clique em "Assinar" vira 409, não duas cobranças.
CREATE UNIQUE INDEX uq_assinatura_em_andamento ON assinatura (usuario_id)
    WHERE situacao IN ('PENDENTE', 'TESTE', 'ATIVA');

-- Cada aviso do provedor de pagamento é aplicado uma vez só, mesmo se chegar repetido.
CREATE TABLE evento_pagamento (
    id             uuid         PRIMARY KEY,
    provedor       varchar(30)  NOT NULL,
    evento_id      varchar(200) NOT NULL,
    tipo           varchar(60)  NOT NULL,
    carga          jsonb        NOT NULL,
    recebido_em    timestamptz  NOT NULL,
    processado_em  timestamptz,
    UNIQUE (provedor, evento_id)
);

-- ============================================================ dados do usuário (sincronizados entre site e app)
-- Cada item é identificado por (usuario, tipo, chave). Para conjuntos (favorito, geladeira) a chave é o id da
-- receita/ingrediente, então dois aparelhos que favoritam a mesma receita offline caem no mesmo registro.
-- Para listas (lista de compras, cardápio, receitas próprias) a chave é o id que o aparelho gerou.
CREATE SEQUENCE seq_dados_usuario;   -- cursor da sincronização: "tudo que mudou depois do 1042"

CREATE TABLE dado_usuario (
    id                uuid         PRIMARY KEY,
    usuario_id        uuid         NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    tipo              varchar(30)  NOT NULL CHECK (tipo IN (
                          'FAVORITO', 'RECENTE', 'ANOTACAO', 'PREPARO', 'COZINHANDO', 'ITEM_LISTA', 'CARDAPIO',
                          'GELADEIRA', 'FEITO', 'MINHA_RECEITA', 'PERFIL', 'NUTRI_PREFS', 'NUTRI_PESO',
                          'NUTRI_ALIMENTO', 'NUTRI_RECEITA', 'COZINHA_SEGURA')),
    chave             varchar(120) NOT NULL CHECK (length(chave) > 0),
    conteudo          jsonb        NOT NULL DEFAULT '{}'::jsonb CHECK (octet_length(conteudo::text) <= 16384),
    conteudo_cifrado  varchar(24000),                            -- tipos sensíveis (nutrição, peso): JSON cifrado
    seq               bigint       NOT NULL,
    versao            integer      NOT NULL CHECK (versao > 0),
    criado_em         timestamptz  NOT NULL,
    atualizado_em     timestamptz  NOT NULL,
    apagado_em        timestamptz,                               -- apagar = marcar; o outro aparelho fica sabendo
    UNIQUE (usuario_id, tipo, chave)
);
CREATE INDEX ix_dado_usuario_seq ON dado_usuario (usuario_id, seq);
CREATE INDEX ix_dado_usuario_apagado ON dado_usuario (apagado_em) WHERE apagado_em IS NOT NULL;

-- Itens apagados ficam 180 dias e depois são removidos de vez. Um aparelho com cursor anterior ao último
-- seq removido recebe 410 e baixa tudo de novo (senão nunca saberia que esses itens saíram).
CREATE TABLE sinc_controle (
    id            smallint PRIMARY KEY CHECK (id = 1),
    seq_purgado   bigint   NOT NULL DEFAULT 0 CHECK (seq_purgado >= 0)
);

-- Fotos do "Eu fiz!" (antes ficavam no IndexedDB do navegador). O arquivo fica no bucket; aqui, só o registro.
CREATE TABLE foto_usuario (
    id             uuid         PRIMARY KEY,
    usuario_id     uuid         NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    chave_objeto   varchar(200) NOT NULL,                       -- gerada pelo servidor, nunca vinda do cliente
    tipo_conteudo  varchar(40)  NOT NULL CHECK (tipo_conteudo IN ('image/jpeg', 'image/png', 'image/webp')),
    bytes          integer      NOT NULL CHECK (bytes > 0),
    largura        integer      NOT NULL CHECK (largura > 0),
    altura         integer      NOT NULL CHECK (altura > 0),
    criado_em      timestamptz  NOT NULL,
    apagado_em     timestamptz
);
CREATE UNIQUE INDEX uq_foto_usuario_chave ON foto_usuario (chave_objeto);
CREATE INDEX ix_foto_usuario_usuario ON foto_usuario (usuario_id);
