-- Dados iniciais e permissões. O V1 só cria estrutura; o que não é estrutura fica aqui.

-- Preços definidos pelo Chicão na v40 (R$ 29,90/mês e R$ 239,90/ano) e os de dólar da versão em inglês.
-- Mudar preço depois = migração nova com UPDATE; o valor de cada compra já fica gravado em assinatura.valor_cobrado.
INSERT INTO plano (id, periodo, preco, moeda) VALUES
    ('MENSAL_BRL', 'MENSAL',  29.90, 'BRL'),
    ('ANUAL_BRL',  'ANUAL',  239.90, 'BRL'),
    ('MENSAL_USD', 'MENSAL',   4.99, 'USD'),
    ('ANUAL_USD',  'ANUAL',   39.99, 'USD');

INSERT INTO sinc_controle (id, seq_purgado) VALUES (1, 0);

-- (Os demais privilégios vêm do ALTER DEFAULT PRIVILEGES de db/usuarios.sql.)
-- O bloco só age se o usuário da aplicação existir; nos testes (Testcontainers) ele não existe.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sabores_app') THEN
        REVOKE UPDATE, DELETE ON evento_pagamento FROM sabores_app;
        REVOKE UPDATE, DELETE ON consentimento FROM sabores_app;
        -- processado_em é a única coluna que muda depois da gravação
        GRANT UPDATE (processado_em) ON evento_pagamento TO sabores_app;
    END IF;
END
$$;
