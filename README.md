# Sabores do Mundo — back-end

Repositórios do projeto: **front-end** (`sabores-do-mundo-frontend`), **back-end** (este) e **banco** (`sabores-do-mundo-banco`).

API em Java 21 + Spring Boot 3.5 + PostgreSQL que guarda as contas, o catálogo de receitas, os dados de cada
pessoa (favoritos, lista de compras, geladeira...) e o Premium. Site e app usam o MESMO servidor e o MESMO
banco: a informação nunca fica diferente entre os dois.

## O que tem nesta pasta

| Pasta | O que é |
|---|---|
| `sabores-api/` | O servidor (código, migrações do banco, testes, Dockerfile, docker-compose) |
| `catalogo/` | Versão 3: as 2.000 receitas (78 países), 429 ingredientes, 249 países e 10 categorias do front v52, em JSON (pt e en) |
| `fotos-receitas/receitas/` | As 180 fotos das receitas (`<id>.webp`) e as miniaturas (`<id>-sm.webp`), já no formato do bucket público |
| `ferramentas/` | Os scripts que extraem o catálogo do front (`extrair_do_artifact.cjs`, `gerar_catalogo.py`), conferem com as regras do importador (`validar_catalogo.py`), geram o SQL de desenvolvimento (`gerar_sql_desenvolvimento.py`) e sobem as fotos (`subir_fotos.sh`) |
| `.github/workflows/ci.yml` | CI: catálogo + testes rápidos → todos os testes em PostgreSQL real → Compose de ponta a ponta |

## Como o front conversa com o back

O front do artifact já tem o modo remoto de login. Ele chama estas rotas, e o back responde exatamente no
formato que o front espera:

| O front chama | O back faz | Respostas que o front entende |
|---|---|---|
| `POST /auth/register {name,email,password}` | cria a conta e já entra | 200 `{user}` · 409 e-mail em uso · 400 dados inválidos |
| `POST /auth/login {email,password}` | entra | 200 `{user}` · 401 senha errada · 429 muitas tentativas |
| `GET /auth/me` | quem está logado | 200 `{user}` · 401 = deslogado |
| `POST /auth/logout` | sai e apaga os cookies | 204 |
| `POST /auth/password-reset {email}` | manda o e-mail de nova senha | 204 sempre (não revela se a conta existe) |
| `POST /auth/delete-account {password}` | exclui a conta (anonimiza) | 204 · 401 senha errada |

Rotas novas, prontas no servidor, que o front ainda NÃO chama (ele ainda guarda tudo no navegador):

| Rota | Para quê |
|---|---|
| `POST /auth/password-reset/confirm {token,password}` | tela "definir nova senha" (link do e-mail) |
| `POST /auth/confirm-email {token}` | confirmar o e-mail |
| `GET /publico/catalogo/versao` · `GET /publico/catalogo/pacote?idioma=pt` | catálogo inteiro, com cache (ETag/304) |
| `GET /publico/planos?moeda=BRL` | planos e preços (R$ 29,90/mês, R$ 239,90/ano) |
| `POST /app/dados/sincronizar` · `GET /app/dados/mudancas?desde=N` | sincronizar favoritos, lista, geladeira etc. entre aparelhos |
| `GET /app/eu` · `GET /app/conta/exportar` | perfil + Premium; baixar todos os meus dados (LGPD) |
| `GET /app/assinatura` · `POST /app/assinatura/comprar {planoId}` · `POST /app/assinatura/cancelar` | Premium |
| `POST /app/fotos` (multipart "arquivo") · `GET /app/fotos/{id}` · `DELETE /app/fotos/{id}` | fotos do "Eu fiz!" |
| `POST /webhooks/{provedor}` | avisos do provedor de pagamento |
| `POST /interno/tarefas/{nome}` | tarefas de manutenção (para hospedagens que desligam o servidor) |

Cada campo que o front guarda hoje no navegador tem um tipo no servidor (tabela completa no começo de
`dados/TipoDeDado.java`): `favorites` → FAVORITO, `shopping` → ITEM_LISTA, `pantry` (Minha geladeira) →
GELADEIRA, `cookedLog` ("Eu fiz!") → FEITO, `myRecipes` → MINHA_RECEITA, nutrição → NUTRI_*, e assim por diante.

**Como ligar o front a esta API:** monte o front com `SABORES_API_URL=https://api.seudominio.com.br python3 montar.py`
(veja o README do front-end). Sem essa variável, o front guarda a conta só no navegador (modo demonstração).

**Próximo passo no front:** um "cliente de sincronização" que manda a fila de mudanças para
`/app/dados/sincronizar` e busca `/app/dados/mudancas`. Sem ele, só o login usa o servidor.

### Regra de domínio (importante)

Os cookies são `SameSite=Strict`: o front e a API precisam estar no mesmo site, por exemplo
`app.seudominio.com.br` (front) e `api.seudominio.com.br` (API), com `SABORES_COOKIE_DOMINIO=seudominio.com.br`.
O front em um domínio e a API em outro (ex.: `vercel.app` + `onrender.com`) NÃO funciona com esta configuração.

## Como o servidor se protege

Em ordem, por onde um pedido passa:

1. **CORS com lista fechada.** Só os endereços do seu front podem chamar a API com cookies. `*` impede a subida.
2. **Freio por IP.** 300 pedidos/min no geral e 20/min nas rotas de conta. Passou: 429 com "tente em N segundos".
3. **Tamanho do pedido.** JSON acima de 64 KB é recusado antes de ser lido. Fotos: até 5 MB.
4. **CSRF.** Todo pedido que muda algo precisa do cabeçalho `X-XSRF-TOKEN` (o front já manda). Outro site
   consegue fazer o navegador enviar os cookies, mas não consegue ler o token.
5. **Sessão só em cookies HttpOnly.** O JavaScript (e um script malicioso) não lê os cookies de sessão.
   Acesso dura 15 min; a renovação é trocada a cada uso, e um token de renovação roubado e reusado derruba
   todas as sessões daquele login. Trocar a senha ou excluir a conta invalida tudo na hora.
6. **Senha.** BCrypt. Login errado leva o mesmo tempo com ou sem conta (não revela quem tem conta) e 5 erros
   seguidos na mesma conta travam o login por alguns minutos.
7. **Dono sempre do token.** Ninguém mexe nos dados de outra pessoa mandando um id no corpo; dado de outra
   pessoa responde 404, como se não existisse. Muitos 404 seguidos de um mesmo usuário = 429.
8. **Premium decidido no servidor.** Recurso Premium sem assinatura é recusado no servidor, não só escondido na tela.
9. **Dados pessoais cifrados no banco** (AES-256-GCM): nome, e-mail e os dados de nutrição. O login acha o
   e-mail por um "índice cego" (HMAC), sem guardar o e-mail aberto.
10. **Fotos limpas.** O servidor confere o conteúdo real (não a extensão), recusa "bombas" de pixels, redesenha
    a imagem (sai sem EXIF/GPS) e guarda num bucket privado. Cada foto abre só para a dona, por link de 10 min.
11. **Pagamento à prova de repetição.** Aviso do provedor só vale com assinatura HMAC válida e recente
    (5 min); o mesmo aviso nunca é aplicado duas vezes; a assinatura nunca "volta atrás".
12. **Banco com dois usuários.** O usuário da aplicação lê e grava dados, mas não apaga tabelas nem reescreve
    o histórico de pagamentos e consentimentos. Consultas têm tempo-limite.
13. **Cabeçalhos** HSTS, CSP, frame deny, Referrer-Policy e Permissions-Policy. Erros no padrão RFC 9457, sem
    SQL, pilha ou dado pessoal na resposta.
14. **Produção travada.** No perfil `prod` nenhum segredo tem valor padrão, e a aplicação se recusa a subir
    com pagamento demo, e-mail em modo log, cookie sem Secure, CORS sem https ou Swagger ligado.
15. **LGPD.** Consentimento gravado com a versão dos termos; exportar todos os dados; excluir a conta anonimiza.

## Fotos das receitas (servidor separado)

Desde a v43 do front, as fotos não ficam mais dentro do app (8 MB → 2,4 MB). Elas moram num **bucket público só
para o catálogo**, separado do bucket privado das fotos do "Eu fiz!".

- No catálogo, cada receita com foto tem `"photo": "receitas/<id>.webp"` (o caminho no bucket) e
  `"photoCredit"`. Nunca uma URL inteira. O banco guarda o mesmo caminho em `receita.foto_chave`, e um CHECK
  recusa qualquer coisa fora desse formato (URL, `../`, outra extensão).
- O pacote do catálogo leva `photo` e `photoCredit` como estão. O front monta o endereço com
  `__SM_FOTOS_BASE + "/" + photo`. Assim, trocar de servidor de fotos não muda o catálogo nem exige nova versão.
- Subir as fotos: `sh ferramentas/subir_fotos.sh <endpoint> <bucket>` (credenciais por variável de ambiente).
- O site precisa liberar o domínio das fotos na CSP dele: `img-src 'self' data: https://fotos.seudominio.com.br`.
- Receitas sem foto hoje (1.820 de 2.000): o front mostra a ilustração do prato. Ver com
  `SELECT id FROM receita WHERE foto_chave IS NULL;`.

## Rodar na sua máquina

Precisa de Docker.

```bash
cd sabores-api
docker compose up --build                               # API em http://localhost:8080
docker compose --profile importar run --rm importar     # importa ../catalogo para o banco
```

Swagger (só no desenvolvimento): http://localhost:8080/swagger-ui.html

Rodar os testes (precisa de Java 21, Maven e Docker, porque os testes sobem um PostgreSQL de verdade):

```bash
cd sabores-api
mvn verify
```

## Colocar em produção

1. Crie o banco e rode `db/usuarios.sql` UMA vez como superusuário (cria os usuários dono e app, com senhas suas).
2. Configure as variáveis de `sabores-api/.env.exemplo` no painel da hospedagem. Gere cada chave com
   `openssl rand -base64 32`. Nunca coloque essas chaves no código nem no chat.
3. Suba a imagem do `Dockerfile` com `SPRING_PROFILES_ACTIVE=prod`. As migrações rodam sozinhas na subida.
4. Importe o catálogo: `java -jar app.jar --spring.profiles.active=prod,importar --catalogo=/caminho/catalogo`.
5. Hospedagem que desliga o servidor sem acesso: `sabores.tarefas.agendadas=false` e agende chamadas a
   `POST /interno/tarefas/emails` (a cada minuto), `fotos` e `assinaturas` (de hora em hora) e `limpeza`
   (1x por dia), com o cabeçalho `X-Tarefa-Segredo`.

## Decisões em aberto (precisam de você)

- **Provedor de pagamento** (web e Google Play). Até escolher, só existe o provedor `demo` (teste grátis de
  7 dias, sem dinheiro), que é recusado em produção. Ligar um real = uma classe nova que implementa
  `ProvedorPagamento`.
- **Domínio** do site e da API (veja a regra de domínio acima).
- **Nutrição por receita**: o catálogo foi gerado com o campo de nutrição vazio. Preencher exige uma fonte de dados confiável (ex.: TACO/USDA).

## Diferenças em relação ao Dossiê técnico

- As rotas de conta seguem o formato que o front já usa (`/auth/*`), não `/api/auth/*`.
- A sessão vai em cookie HttpOnly com renovação silenciosa no servidor (o front não tem rota de "renovar"),
  não em cabeçalho `Bearer`.
- Os dados de cada pessoa ficam numa tabela genérica (`dado_usuario`: tipo + chave + conteúdo) com cursor de
  sincronização, em vez de uma tabela por tipo. Um tipo novo no front não exige tabela nova.
- Ids do catálogo são os slugs do artifact (`br-feijoada`), não uuid: são estáveis e o front já usa.
- Limites de requisição ficam na memória: com 2 ou mais instâncias, trocar por Redis.

## Subir para o GitHub

Crie no GitHub um repositório **privado** e vazio chamado `sabores-do-mundo-backend`. Depois, nesta pasta:

```bash
git init -b main
git add .
git status            # confira: NÃO pode aparecer .env nem *-teste.html
git commit -m "Sabores do Mundo: backend"
git remote add origin https://github.com/chicao1125cap-lab/sabores-do-mundo-backend.git
git push -u origin main
```

Para um amigo ver um repositório privado: **Settings → Collaborators → Add people**.
