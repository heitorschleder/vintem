# Como funciona o Vintém (guia de estudo)

Este guia explica o Vintém para quem vai defender o projeto numa entrevista: o ledger, os
pagamentos, os webhooks, a observabilidade, o painel do lojista e a conta digital. A versão curta em
inglês, para recrutador, é o [case study](case-study.md).

## Mapa

| Parte | Pasta | Seção deste guia | ADRs |
|---|---|---|---|
| Ledger de partidas dobradas | `services/ledger` | Partidas dobradas, POST /journal-entries | 0002, 0003 |
| Pagamentos (cartão e Pix) | `services/payments` | Pagamentos | 0004, 0005 |
| Lojistas, webhooks, antifraude | `services/payments` | Lojistas, API keys, webhooks e antifraude | 0006, 0007, 0008 |
| Traces, métricas, teste de carga | `infra/`, `load/` | Observabilidade e teste de carga | 0009 |
| Painel do lojista | `apps/dashboard` | Painel do lojista | 0010 |
| Conta digital (backend e app) | `services/wallet`, `apps/mobile` | Conta digital | 0011 |
| BR Code (Pix copia e cola) | `libs/pix` | Pagamentos, Copia e cola | |

## Roteiro de 5 minutos

Para apresentar o projeto numa entrevista, nesta ordem:

1. **O problema (30 s).** Num sistema de pagamento, o dinheiro se move uma vez só, o saldo não fica
   negativo por condição de corrida, e nada se perde quando uma dependência cai.
2. **O ledger (1 min).** Partidas dobradas, saldo guardado na conta, contas travadas em ordem de id.
   Mostrar o `ConcurrencyTest.parallelDebitsNeverOverdraw` e dizer que ele quebra sem o `FOR UPDATE`.
3. **Um pagamento que atravessa dois bancos (1 min 30 s).** Operação `PENDING` antes, ledger com a
   chave `payments:<id da operação>`, resposta guardada. Ledger fora: 503, e o retry ou o resumer
   termina uma vez só. Depois o outbox, o Kafka e os webhooks com retry.
4. **O que o teste de carga mostrou (1 min).** O relay preso em ~200 eventos/s, o full scan sem
   índice, e a conta quente como limite que sobrou.
5. **O que a revisão pegou (1 min).** O `SELECT … FOR UPDATE` que não travava nada no login (seção
   Sessão). É a melhor história: o código parecia certo e só requisições em paralelo num CPF novo mostraram.

Se perguntarem do front: o painel é BFF e o token da sessão nunca chega no navegador; o app guarda o token
só na memória.

## Partidas dobradas em uma página

Todo movimento de dinheiro é um **lançamento** (`journal_entry`) com duas ou mais **partidas**
(`posting`). Cada partida é um débito ou um crédito numa conta. Num lançamento válido, a soma dos
débitos é igual à soma dos créditos em cada moeda. Por isso o ledger inteiro sempre fecha em zero,
e o `LedgerInvariantTest` confere isso no fim da suíte.

Cada tipo de conta tem um lado natural, que é o lado que aumenta o saldo:

| Tipo | Lado natural | Exemplo no Vintém |
|---|---|---|
| ASSET (ativo) | débito | `sandbox:cash`, o dinheiro no banco liquidante |
| LIABILITY (passivo) | crédito | carteira do cliente: é dinheiro que devemos a ele |
| EQUITY | crédito | capital |
| REVENUE (receita) | crédito | tarifas cobradas |
| EXPENSE (despesa) | débito | custo de processamento |

Exemplo: um depósito de R$ 1.500,00 na carteira da Ana é débito de 150000 em `sandbox:cash` (o
ativo cresce) e crédito de 150000 na carteira (o passivo cresce). Uma transferência Ana para Bruno é
débito na carteira da Ana (o passivo diminui) e crédito na do Bruno.

Valores são sempre `long` em centavos mais o código ISO da moeda. Nada de `double`.

## O que acontece num POST /journal-entries

Tudo numa transação só (`PostingService.post`):

1. Valida o formato: pelo menos duas partidas, valores positivos, débito igual a crédito por moeda
   (`EntryValidator`).
2. Tenta gravar o lançamento com a `Idempotency-Key`. Se a chave já existe, devolve o lançamento
   original (mesmo corpo) ou 409 (corpo diferente). Detalhes na ADR 0003.
3. Trava as contas envolvidas com `SELECT ... FOR UPDATE`, sempre em ordem de id.
4. Confere a moeda de cada partida contra a moeda da conta.
5. Calcula o saldo de cada partida e grava `balance_after_minor` (vira o extrato).
6. Confere o saldo final de cada conta que não pode ficar negativa.
7. Atualiza o saldo nas contas. Se qualquer passo falhar, tudo volta atrás, inclusive a chave.

## Perguntas que costumam aparecer

**Por que guardar o saldo na conta em vez de somar as partidas?** Leitura de saldo vira uma busca
por chave primária. O custo é serializar escritas na mesma conta (ADR 0002).

**Por que travar em ordem de id?** Se A para B trava A e depois B, e B para A trava B e depois A,
as duas transações podem esperar uma pela outra para sempre (deadlock). Com ordem fixa, as duas
tentam travar A primeiro, e uma espera a outra terminar.

**Por que não lock otimista?** Funciona, mas numa conta muito disputada a maioria das tentativas
falha e precisa repetir. Com `FOR UPDATE` as requisições fazem fila no banco.

**E se duas requisições com a mesma chave chegarem juntas?** O índice único faz a segunda esperar a
primeira terminar. Se a primeira gravou, a segunda devolve o mesmo lançamento. O
`ConcurrencyTest.sameKeyInParallelPostsOnce` dispara 10 threads com a mesma chave.

**Como provar que o saldo nunca fica negativo?** `ConcurrencyTest.parallelDebitsNeverOverdraw`:
saldo de 100, 20 débitos de 10 em paralelo, exatamente 10 passam. Se tirar o `FOR UPDATE` do
`AccountRepository.lockAll`, o teste quebra.

**Como corrigir um lançamento errado?** Lançamentos são imutáveis. A correção é um novo lançamento
no sentido contrário (estorno), e o histórico mostra as duas coisas.

# Pagamentos (`services/payments`)

O serviço de pagamentos cuida de Pix e cartão no sandbox. Ele tem banco próprio e nunca mexe em
saldo: quem guarda dinheiro é o ledger. Pagamentos só pede lançamentos ao ledger por HTTP.

## Estados

- Cartão: `AUTHORIZED` (autorizado, nada de dinheiro mexeu ainda) → `CAPTURED` (capturado, o lojista
  recebe) → `PARTIALLY_REFUNDED` / `REFUNDED`. Uma autorização também pode ser cancelada (`VOIDED`).
  Cartão recusado fica `DECLINED`.
- Pix: `PENDING` (cobrança criada, com o "copia e cola") → `PAID` → estornos. Passou da validade sem
  pagamento, aparece como `EXPIRED` (calculado na leitura, nada é gravado).

## Por que existe a tabela `payment_operation`

Capturar um cartão precisa mudar o pagamento (banco de pagamentos) e lançar no ledger (outro banco).
Não dá para ter uma transação só nos dois. A solução é gravar a intenção antes:

1. Transação 1: trava o pagamento, confere estado e valor, grava a operação como `PENDING`.
2. Chama o ledger com a chave `payments:<id da operação>`.
3. Transação 2: marca a operação `SUCCEEDED`, atualiza o pagamento, grava o evento no outbox e a
   resposta da `Idempotency-Key`.

Se o ledger cair no passo 2, a operação fica `PENDING` e o cliente recebe 503. Quando o cliente
repete com a mesma `Idempotency-Key`, o serviço retoma a mesma operação. Se ninguém repetir, o
`PendingOperationResumer` retoma sozinho depois de 10 segundos. Como a chave no ledger é o id da
operação, mesmo que a primeira chamada tenha chegado lá, o dinheiro mexe uma vez só.

## Duas camadas de idempotência

- Na borda (`idempotency_record`): guarda a resposta de cada `Idempotency-Key`. Repetição devolve a
  mesma resposta com `Idempotent-Replayed: true`. Mesma chave com outro corpo dá 409.
- No ledger (`journal_entry.idempotency_key`): a última barreira. Mesmo que pagamentos chame duas
  vezes, o lançamento é um só.

**Quanto tempo a chave vale (P9, ADR 0017).** O `RetentionJob` roda de hora em hora e apaga as chaves
`DONE` terminadas há mais de 24 horas. Depois disso a mesma chave vira uma requisição nova. A conta
começa em `completed_at` (quando a resposta foi gravada), não em `created_at`: uma operação pode ficar
pendente dias com o ledger fora, e se a idade contasse do pedido, a chave sumiria logo depois de
terminar e o próximo retry com ela faria um segundo estorno. Achado na revisão; o
`RetentionJobTest.retentionCountsFromCompletionNotFromTheClaim` cobre. Chaves `IN_PROGRESS`
nunca saem: elas esperam uma operação pendente, e apagar deixaria um retry começar uma segunda operação.
Por isso o cleanup do starter continua desligado, porque ele apaga por idade sem olhar o status. O mesmo
job apaga as linhas do outbox publicadas há mais de 24 horas; as não publicadas ficam, de qualquer idade.
Ele apaga em lotes de 1000, cada lote numa transação, para o primeiro run depois de um teste de carga
não segurar um `DELETE` enorme.

## Estornos em paralelo

Dez estornos de 30 chegando juntos num pagamento capturado de 100: cada um trava a linha do
pagamento, então eles entram em fila. O valor disponível desconta os estornos ainda `PENDING`, e é
isso que impede passar de 100 mesmo com o ledger lento. `LedgerOutageTest.pendingRefundsReserveTheirAmount`
prova: com o ledger fora, três estornos de 30 ficam pendentes e o quarto já é recusado.

## Outbox

Toda mudança de estado grava uma linha em `outbox_message` na mesma transação (`PaymentEvents.append`).
O relay lê as
linhas não publicadas em ordem, manda para o Kafka (chave = id do pagamento, para manter a ordem por
pagamento) e marca como publicadas. Kafka fora do ar: as linhas ficam esperando, com `attempts` e
`last_error`, e saem na ordem quando ele volta. A entrega é "pelo menos uma vez", então quem consome
deduplica pelo header `event-id` (ADR 0005).

Desde o S1c, o relay, a tabela e as métricas vêm do `spring-outbox-idempotency-starter`, copiado em
`libs/reliability` (ADR 0015). O payments só monta o evento. Por que copiar o código e não usar como
dependência: o starter não é publicado e o repositório dele é privado, então o CI não conseguiria
baixá-lo sem um segredo. A migração `V9` renomeia a tabela antiga em vez de criar outra, para os eventos
que ainda não saíram continuarem na fila com o mesmo `event-id`. A idempotência continua sendo a do
payments: uma operação pode terminar minutos depois, num job, e o starter não cobre esse caso.

## Perguntas que costumam aparecer

**Por que não guardar o número do cartão?** Não precisa, e guardar exigiria PCI DSS. O pagamento
guarda só os quatro últimos dígitos. Nem a impressão digital da `Idempotency-Key` usa o número
inteiro: SHA-256 de um número de cartão dá para quebrar por força bruta.

**O que é o "copia e cola" do Pix?** Um BR Code: campos no formato EMV (id, tamanho, valor), com a
chave do recebedor, o valor, o nome, a cidade e o txid, terminando com um CRC16. `BrCode.payload`
monta e o `BrCodeTest` confere o CRC com o valor de referência do algoritmo.

**Por que o teste sobe o ledger de verdade?** Com um mock, um erro de contrato (campo com outro nome,
status diferente) passaria. O `PaymentsTestBase` sobe o `LedgerApplication` na mesma JVM, com
Postgres e Kafka em containers.

## Documento OpenAPI

O payments gera a descrição da própria API a partir dos controllers (springdoc) e a serve em
`GET /v3/api-docs`, sem API key. Uma cópia fica versionada em `docs/openapi/payments.json`; é ela que
o SDK e o Prosa leem.

- **Por que gerar e não escrever à mão?** Um arquivo escrito à mão fica velho sem ninguém notar. Aqui
  o `OpenApiDriftTest` roda no `./gradlew build`: se o código mudou e a cópia não, o build quebra e
  diz quais caminhos (JSON Pointer) diferem e qual comando rodar (`./gradlew
  :services:payments:updateOpenApi`).
- **Onde precisou de anotação:** os POSTs que movem dinheiro devolvem o JSON guardado como `String`
  (para o replay da chave de idempotência ser idêntico à primeira resposta). O springdoc veria só
  "string"; o `@ApiResponse` diz que o corpo é um `PaymentResponse`.
- **Por que o documento é estável:** a URL do servidor é fixa (`http://localhost:8411`), não a porta
  aleatória do teste, e as chaves e tags saem ordenadas. Detalhes na ADR 0016.

# Lojistas, API keys, webhooks e antifraude (P3)

## Lojista e API key

Cada lojista (`merchant`) tem uma conta no ledger (passivo em BRL) e uma ou mais API keys. A chave
tem o formato `vk_test_` + 32 caracteres aleatórios. O banco guarda só o SHA-256 da chave e os quatro
últimos caracteres (para o lojista reconhecer qual é qual). A chave aparece uma vez, na criação.

O `MerchantAuthFilter` lê `Authorization: Bearer ...`, calcula o hash e procura o lojista. Sem chave
válida a resposta é 401. Com chave válida, o lojista vai para um atributo da requisição e os
controllers recebem ele como parâmetro. Daí em diante tudo filtra por `merchant_id`.

**Por que SHA-256 e não bcrypt?** bcrypt é lento de propósito para proteger senha fraca escolhida por
gente. A chave tem uns 190 bits aleatórios: ninguém quebra isso por força bruta, e um hash lento só
deixaria toda requisição mais lenta (ADR 0006).

**Por que 404 e não 403 no pagamento de outro lojista?** Com 403 o atacante descobre que o id existe.
Com 404 ele não aprende nada.

**Por que a `Idempotency-Key` passou a ser por lojista?** Antes ela era global. Se dois lojistas
usassem a mesma chave (`pedido-1`, por exemplo), o segundo recebia a resposta guardada do primeiro,
com os dados do pagamento de outra loja. Agora a chave primária é `(merchant_id, key)`. O
`TenantIsolationTest` prova.

## Webhooks

O caminho de um evento até a loja:

1. A mudança de estado grava o evento no outbox (igual ao P2).
2. O relay publica no Kafka.
3. O `WebhookEventListener` consome o tópico, como qualquer outro consumidor, e o `WebhookFanout`
   grava uma linha em `webhook_delivery` para cada endpoint ativo do lojista. A restrição
   `UNIQUE (endpoint_id, event_id)` faz o mesmo evento entregue duas vezes pelo Kafka virar uma
   entrega só.
4. O `WebhookDispatcher` roda a cada segundo, pega as entregas vencidas e faz o POST assinado.

**Por que não chamar o endpoint da loja dentro da requisição de pagamento?** Porque aí o pagamento
fica tão lento e instável quanto o pior servidor de lojista. Separando, a loja pode ficar fora do ar
por horas e nenhum pagamento sente.

**Como dois dispatchers não mandam a mesma entrega?** Ao pegar as entregas, um único `UPDATE` com
`FOR UPDATE SKIP LOCKED` soma a tentativa e empurra `next_attempt_at` 30 segundos para frente (um
"lease"). O outro dispatcher pula essas linhas. A chamada HTTP acontece fora da transação, então
nenhuma trava fica presa esperando a loja responder. Se o processo morrer no meio, o lease vence e a
entrega sai de novo: é "pelo menos uma vez", e a loja deduplica pelo `webhook-id`.

**Ordem de entrega:** o dispatcher pega as entregas vencidas da mais antiga para a mais nova
(`next_attempt_at`, depois `created_at`). Num lote, a loja recebe `payment.authorized` antes de
`payment.captured` (`WebhookDispatchTest.aBatchIsSentOldestFirst`). Entre lotes não há garantia:
um retry ou dois dispatchers podem inverter a ordem. Por isso a loja deve olhar `payment.status` e
`payment.updatedAt`, não a ordem de chegada (ADR 0007).

**Backoff:** a espera dobra a cada falha, começando em 15 s, com teto de 1 h, e varia ±20% (jitter)
para mil entregas que falharam juntas não voltarem todas no mesmo segundo. Depois de 8 tentativas
(uns 32 minutos) a entrega vira `FAILED`, e o lojista pode mandar de novo pelo
`POST /webhook-deliveries/{id}/retry`.

**Assinatura:** segue o padrão aberto Standard Webhooks. HMAC-SHA256 de `id.timestamp.corpo` com o
segredo `whsec_...` do endpoint. A loja recalcula e compara. O timestamp entra na assinatura para
ninguém reaproveitar uma requisição antiga capturada (replay): a loja recusa timestamps com mais de
5 minutos. O `WebhookSignatureTest` usa o vetor de referência da especificação.

**SSRF:** se o lojista cadastra `http://169.254.169.254/...` ou `http://localhost:5432`, o servidor
faria requisições para dentro da própria rede. O sandbox aceita endereços privados de propósito (a
demo usa um receptor na máquina do desenvolvedor). Em produção seria preciso resolver o DNS e
recusar faixas privadas na hora do envio (ADR 0007).

## Antifraude

Antes de chamar o processador sandbox, o `RiskEngine` roda quatro regras e soma os pontos:

| Regra | Dispara quando | Pontos |
|---|---|---|
| `high_amount` | valor ≥ R$ 5.000,00 | 40 |
| `card_velocity` | 5 ou mais pagamentos com o cartão nos últimos 10 minutos, em qualquer loja | 60 |
| `repeated_declines` | 3 ou mais recusas do processador para o cartão na última hora | 100 |
| `blocked_card` | o lojista bloqueou o cartão | 100 |

Com 100 pontos ou mais o pagamento fica `DECLINED` com `risk_declined` e o processador nem é chamado.
A resposta mostra a pontuação e as regras que dispararam.

**Como saber que é o mesmo cartão sem guardar o número?** `card_fingerprint` = HMAC-SHA256 do número
com uma chave do servidor. Um SHA-256 puro não serve: só existem uns bilhões de números de cartão
com um prefixo conhecido, dá para testar todos. Com a chave secreta, não dá.

**Por que a recusa por risco não conta como recusa?** Senão o bloqueio de `repeated_declines` se
renovaria sozinho a cada tentativa e nunca acabaria. Assim ele vence uma hora depois da última
recusa do processador. O `CardRiskApiTest` avança o relógio 61 minutos e confere.

**Por que só cartão?** A cobrança Pix é criada pelo próprio lojista e paga pelo banco do pagador,
que faz as verificações dele. No momento da cobrança não existe dado do pagador para avaliar
(ADR 0008).

**Limitação conhecida:** duas tentativas no mesmo instante podem as duas ver a contagem um abaixo do
limite de velocidade. Para uma pontuação isso é aceitável; um limite rígido precisaria de trava.

# Observabilidade e teste de carga (P4)

## Três perguntas, três ferramentas

- **Está lento ou falhando?** Métricas no Prometheus, vistas no painel *Vintém payments* do Grafana
  (<http://localhost:3410>). Latência p95/p99 por rota, erros, pagamentos por status, fila do outbox.
  A latência do ledger aparece duas vezes: *Ledger calls from payments* é a medição do cliente HTTP
  do payments (a ida e volta inteira) e *Ledger server time* é a medição do próprio ledger, que começa
  quando uma thread do ledger pega a requisição. A diferença entre os dois é tempo gasto fora do
  tratamento da requisição: rede, abertura de conexão ou fila esperando uma thread livre no ledger.
- **Onde foi o tempo desta requisição?** Trace no Tempo. Cada etapa vira um *span* com início e fim;
  os spans de uma requisição formam um trace com o mesmo `traceId`.
- **O que aconteceu exatamente?** Logs (`docker compose logs payments`). Cada linha traz o `traceId`,
  então dá para ir do log para o trace.

## Como o trace atravessa serviços

O Spring (Micrometer Observation + ponte OpenTelemetry) cria um span para cada requisição HTTP
recebida e para cada chamada HTTP feita. Na chamada ao ledger ele manda o cabeçalho W3C
`traceparent` (`00-<traceId>-<spanId>-01`); o ledger lê o cabeçalho e continua o mesmo trace. No
Kafka é igual: o produtor grava `traceparent` no cabeçalho da mensagem e o consumidor continua.

## O salto do outbox

O problema: o evento é gravado na tabela `outbox_message` dentro da transação do pagamento e só é
publicado depois, por outra thread (o relay). Nada liga as duas pontas, porque o contexto de trace
vive na thread da requisição.

A solução: o `Outbox.append` do starter grava o `traceparent` atual na coluna `trace_parent`. O relay
abre um span `outbox.publish` com esse pai e publica dentro dele. O span do produtor Kafka e o
cabeçalho da mensagem vêm dele, e o consumidor de webhooks continua o trace. Resultado: um trace
com requisição → ledger → outbox → Kafka → consumidor. O `OutboxTracingTest` confere isso com um
exportador de spans em memória.

O envio do webhook fica num trace próprio (`webhook.send`): pode acontecer horas depois, em várias
tentativas. O span leva o id do evento para cruzar os dois. A URL não vai no span porque o lojista
pode pôr um token nela.

## Métricas que valem a pena olhar

- `vintem_payments_total{method,status,reason}`: contado no `afterCommit`. Se a transação faz
  rollback, não conta; um replay de idempotency key nem chega ali. O `PaymentMetricsTest` cobre os
  dois casos.
- `reliability_outbox_pending` e `reliability_outbox_oldest_age_seconds`: se sobem e não descem, o Kafka está
  fora ou o relay não dá conta. A API continua rápida nesse caso, por isso precisa de métrica própria.
- Histogramas de latência com *exemplars*: cada bucket guarda o `trace_id` de uma requisição de
  exemplo. No Grafana, clicar no ponto abre o trace.

Labels são conjuntos pequenos e fixos (método, status, motivo, regra). Nunca id de pagamento ou URL:
cada valor diferente vira uma série nova no Prometheus.

## O que o teste de carga encontrou

Detalhes em `docs/load-test.md`. Resumo para explicar numa entrevista:

1. **O relay do outbox tinha teto de ~200 eventos/s** (um lote de 100 a cada 500 ms). Com 300
   iterações/s a API seguia rápida, mas a fila chegou a 84 mil eventos e os webhooks atrasaram quase
   4 minutos. Só a métrica do outbox mostrava. Correção: continuar publicando enquanto o lote vem cheio.
2. **Cada captura fazia full scan na tabela de idempotência.** `completeOperation` busca por
   `operation_id`, que não tinha índice. O Postgres foi a 700 % de CPU e o throughput caía a cada
   rodada, porque a tabela crescia. Aumentar o pool de conexões piorou (mais scans ao mesmo tempo).
   Diagnóstico com `pg_stat_user_tables` (`seq_scan`, `seq_tup_read`); correção com um índice
   parcial e um teste que roda `EXPLAIN` com `enable_seqscan = off`.
3. **O limite atual é a trava de linha no ledger.** Perto de 600 iterações/s, toda captura credita a
   mesma carteira e debita a mesma conta de compensação; o ledger trava essas linhas (ADR 0002), então
   as transações fazem fila. CPU sobrando, conexões esperando em `Lock: tuple`. É o problema de
   "conta quente". Saídas conhecidas: dividir a conta de compensação em várias, ou lançar em lote.

# Painel do lojista (`apps/dashboard`, P5)

O painel é um app Next.js (App Router) em TypeScript. Ele tem estas telas: pagamentos (lista e
detalhe, com captura, cancelamento e estorno), API keys, webhooks (endpoints e log de entregas), time
(membros e convites), login e a página pública de convite.

## Quem entra no painel (E8, ADR 0021)

O lojista entra com e-mail e senha. Os usuários moram no serviço de pagamentos, junto dos lojistas:
cada um pertence a um lojista e tem um papel, `OWNER` (dono, muda tudo) ou `VIEWER` (só lê). O login
(`POST /sessions`) devolve um token opaco `vs_…` de 8 horas; o banco guarda só o SHA-256 dele. O
servidor do painel guarda o token num cookie `httpOnly` e `SameSite=Strict` (`vintem_session`) e
manda ele como `Authorization: Bearer` em toda chamada. As páginas são server components e cada botão
é uma server action, então o token nunca chega no JavaScript da página (ADR 0010).

**Por que não um SPA chamando a API direto?** O token move dinheiro (de um dono). No navegador,
qualquer script injetado na página consegue ler ele. Ainda precisaria de CORS no serviço de pagamentos.

**Por que o usuário mora em payments e não no painel?** Se o painel guardasse os usuários, ele
chamaria a API com uma API key de acesso total, e o limite do viewer existiria só no código do painel.
Com a sessão em payments, quem barra o viewer é a própria API.

**Como o viewer é barrado?** Num lugar só: o filtro que lê o bearer (`MerchantAuthFilter`). Sessão de
viewer com método que não seja `GET`, `HEAD` ou `OPTIONS` leva `403 forbidden`, menos o logout. Um
endpoint novo de escrita já nasce fechado para viewer. O painel esconde os botões que o viewer não
pode usar e mostra um aviso no lugar, mas a garantia é a API.

**E as API keys?** Continuam valendo em toda a API, para servidores. Só não abrem mais o painel e não
mexem no time (`/team` responde 403 para API key): uma chave vazada não consegue colocar uma pessoa
para dentro.

**Login errado.** E-mail desconhecido e senha errada dão o mesmo `401 invalid-credentials`, com o mesmo
custo de BCrypt (compara com um hash de mentira quando o e-mail não existe). Cinco falhas seguidas
travam o e-mail digitado por 15 minutos, exista ou não um usuário com ele, igual a carteira faz por CPF.

**Convite.** O dono convida um e-mail com um papel e recebe um link com token `vi_…`, mostrado uma vez.
O sandbox não manda e-mail: o dono copia o link. Quem abre o link vê o lojista e o papel, escolhe nome
e senha, e entra. O aceite cria o usuário, apaga o convite e abre a sessão numa transação só, com o
convite travado (`FOR UPDATE`), então dois cliques criam um usuário. O primeiro dono vem do operador:
`POST /admin/merchants` com `ownerEmail` devolve o convite junto da primeira API key.

**Remover alguém.** Apagar o usuário apaga as sessões dele em cascata, e a próxima chamada dele volta
401. O último dono não sai (`409 last-owner`), pela mesma razão que a última API key não é revogada.

**O que acontece quando a sessão acaba?** A próxima chamada volta 401. Uma página não pode apagar
cookie enquanto renderiza, então ela redireciona para `/session/end`, um route handler que apaga o
cookie e abre o login com o motivo (`session-ended`).

## Links de pagamento (P14, ADR 0023)

O lojista cria um link (valor, descrição e, se quiser, validade) e manda a URL para o comprador. A
página `/pay/<id>` é do painel, mas não pede login: mostra o nome da loja, o valor, um QR Code Pix e um
formulário de cartão. Um link é pago **uma vez**; depois disso a página diz "Paid".

**Onde fica o estado?** Numa tabela `payment_link` (OPEN ou PAID; EXPIRED é calculado na leitura, como
a cobrança Pix vencida). Cada pagamento feito pelo link leva `payment.payment_link_id`. Quem marca o
link como pago é o `OperationCompleter.apply`, o mesmo lugar onde toda captura e toda liquidação Pix
viram realidade: cartão, banco sandbox, carteira Vintém (E1) e o resumer passam por ali. Na mesma
transação ele grava o link como PAID e põe `payment_link.paid` no outbox, então o webhook sai exatamente
quando o dinheiro entrou.

**Pix.** O link tem no máximo uma cobrança Pix válida. Pedir o código de novo devolve a mesma; quando
ela vence (30 min, ou antes se o link vencer antes), a próxima é nova. É uma cobrança Pix comum, por
isso a carteira paga sem mudar nada. O QR é desenhado no servidor do painel a partir do BR Code
(`qrcode` só gera a matriz; o SVG é nosso), sem serviço de fora.

**Cartão.** Autoriza e já reserva a captura do valor todo na mesma transação; depois posta no ledger
como qualquer captura. Recusado, o link continua aberto. Ledger fora do ar: a resposta é `202`, o
pagamento fica AUTHORIZED com a captura pendente, e o resumer termina sozinho.

**Como garantir um pagamento só?** Dois compradores ao mesmo tempo, um no cartão e outro na carteira:

1. Todo caminho trava a linha do link primeiro (`SELECT ... FOR UPDATE`).
2. O cartão trava também as cobranças Pix ainda não pagas do link e recusa se algum pagamento do link
   tem operação PENDING (`payment-link-payment-in-progress`).
3. Aprovado o cartão, ele vence essas cobranças na hora (`pix_expires_at = now`). Banco ou carteira que
   tentar pagar depois leva `pix-charge-expired`.
4. Se a carteira chegou antes, ela segura a linha da cobrança; o cartão espera, e quando entra vê a
   liquidação PENDING e recusa.

**Por que a ordem dos locks importa?** O cartão trava link → cobrança Pix. Se o `apply` de uma
liquidação travasse cobrança → link, os dois podiam se esperar para sempre (deadlock; o Postgres mata um
e alguém recebe erro). Por isso o `apply` trava o link antes do pagamento. Regra: link primeiro, sempre.

**A página pública vaza algo?** Ela chama `/public/payment-links/{id}` (sem credencial). A resposta tem o
nome da loja, valor, descrição, status e o código Pix aberto; não tem id do lojista, id de pagamento nem
dados de risco. O id do link é um UUID aleatório: quem tem a URL é quem deveria ter.

**Como a página sabe que o Pix caiu?** Enquanto o QR está na tela, um componente cliente chama
`router.refresh()` a cada 4 s (só com a aba visível). O servidor relê o link; quando ele vira PAID, a
página troca o QR pelo aviso de pago.

## Clique duplo no estorno

Cada formulário de pagamento (capturar, cancelar, estornar) leva uma `Idempotency-Key` gerada quando
a página é renderizada, num campo escondido. Dois cliques, ou o mesmo POST reenviado, mandam a mesma
chave, e a API de pagamentos aplica a operação uma vez. Recarregar a página gera chaves novas, e é
isso mesmo que se quer: página nova, pedido novo. O botão também fica desabilitado enquanto a ação
roda, mas é a chave que garante, não o botão. O teste e2e `refund submitted twice moves money once`
envia o mesmo formulário duas vezes e confere que o estorno saiu uma vez.

**Por que o painel não confere o valor do estorno antes de chamar a API?** Porque erraria num caso.
Se o primeiro envio já estornou tudo, o segundo (mesma chave) acharia que não sobra nada e mostraria
erro, embora a API fosse só repetir a resposta de sucesso. Quem confere o valor é a API
(`amount-exceeds-available`), e o painel traduz o erro para uma frase.

## Valores em centavos

O painel nunca converte dinheiro para número com casas decimais. `formatMinor` monta `R$ 1.234,56`
a partir dos dígitos do inteiro. `parseAmount` lê o que a pessoa digitou (`20`, `20,50`, `20.50`,
`1.234,56`) direto para centavos. O último `,` ou `.` seguido de um ou dois dígitos é o separador
decimal. Os outros separadores têm que ser `.` entre grupos de três dígitos. `12,345` é recusado em
vez de adivinhado: pode ser doze reais ou doze mil.

## Chave nova e segredo de webhook

A API devolve a chave nova (e o segredo `whsec_` do endpoint) uma vez só. O painel mostra o valor no
resultado da ação que criou, com botão de copiar, e em nenhum outro lugar: nem URL, nem redirect,
nem log. Recarregou a página, sumiu. O teste e2e `new API key is shown once` confere isso.

## Perguntas que costumam aparecer

**Como o painel mostra erro quando o serviço de pagamentos cai?** O login mostra "The payments
service cannot be reached". As páginas caem num error boundary com "Try again". Existem dois: um
dentro do layout logado, que mantém a navegação, e um na raiz, para quando o próprio layout falha
(ele busca o nome do lojista).

**Por que CSS Modules e não uma biblioteca de componentes?** O painel tem poucas peças (tabela,
botão, campo, aviso, selo de status). Os tokens em `app/tokens.css` (cores, tipografia, espaçamento)
são o começo do design system que o item S3 vai extrair. Uma biblioteca traria a cara dela.

**Como o status aparece sem depender só de cor?** Todo selo tem o texto ("Captured", "Retrying"). A
cor repete o que o texto diz.

# Conta digital (`services/wallet`, P6)

O `wallet` é o backend do app de conta digital. Ele guarda os correntistas (nome, CPF, conta no
ledger, hash BCrypt da senha), as sessões, as chaves Pix e as transferências. Saldo ele não guarda:
`/me` e o extrato leem o ledger a cada chamada, e toda transferência vira um lançamento no ledger.
Decisões no ADR 0011.

Correntistas de exemplo (seed): Ana Lima (CPF `529.982.247-25`, conta `…0003`, R$ 1.500,00) e Bruno
Souza (`111.444.777-35`, conta `…0004`), senha `vintem-sandbox`. Os CPFs são inventados, só passam no
dígito verificador.

## Sessão

- `POST /sessions` com CPF e senha devolve um token opaco: `vw_` + 32 bytes aleatórios em base64url.
  O banco guarda só o SHA-256 do token. Quem copiar a tabela não consegue se passar por ninguém.
- O token vale 12 horas; `DELETE /sessions/current` apaga a sessão na hora. Com JWT isso exigiria
  uma lista de tokens revogados, então para um serviço só o token opaco é mais simples.
- CPF desconhecido e senha errada dão a mesma resposta (`401 invalid-credentials`) e custam o mesmo
  BCrypt, para a API não dizer quem tem conta.
- Cinco senhas erradas seguidas travam o correntista por 15 minutos (`429` com `Retry-After`). O
  contador é gravado numa transação que termina antes de a resposta de erro sair; senão o rollback
  apagaria a tentativa.
- O app guarda o token só na memória: fechou o app, entra de novo. Num app de produção haveria um
  refresh token no armazenamento seguro de cada plataforma.

**O bug do bloqueio (achado na revisão, corrigido no P6F).** A primeira versão travava a linha do CPF
em `sign_in_throttle` com `SELECT … FOR UPDATE`. Só que um CPF sem falhas recentes não tem linha, e
um `FOR UPDATE` que não encontra linha não trava nada. Com uma rajada de senhas erradas em paralelo num
CPF novo, 25 chegaram ao BCrypt e voltaram 401, quando o limite era 5. E o login com sucesso apagava
a linha, então a brecha voltava depois de cada acesso. A correção:

1. `INSERT … ON CONFLICT DO NOTHING` cria a linha vazia antes do `SELECT … FOR UPDATE`. Agora sempre
   existe o que travar, e as tentativas do mesmo CPF fazem fila.
2. `reset` zera o contador em vez de apagar a linha.
3. Uma tentativa bloqueada (`429`) ainda roda um BCrypt falso, para responder no mesmo tempo
   que as outras. Esse BCrypt saiu de dentro da transação: antes ele segurava a trava da linha e uma
   conexão do pool, e uma rajada num CPF bloqueado podia esgotar o pool para todo mundo.

Testes: `SignInThrottleConcurrencyTest` (CPF novo e depois de um login com sucesso: no máximo 5 ×
401, o resto 429) e `LockedSignInTest`.

**E a tabela não cresce para sempre? (P9).** Como a linha agora fica, todo CPF digitado deixava uma.
O `SignInThrottleCleanup` apaga de hora em hora as linhas sem bloqueio ativo e sem falha há 24 horas
(coluna nova `last_failed_at`). O cuidado: uma tentativa pode estar segurando a linha com `FOR UPDATE`
na hora do `DELETE`. O `DELETE` espera e, quando a trava sai, confere as condições de novo na própria
linha. Se a tentativa gravou uma falha, `last_failed_at` mudou e a linha fica. O
`SignInThrottleCleanupTest` reproduz essa corrida; sem a segunda conferência, a falha some.

**Por que isso é bom para entrevista?** Porque a lição vale para qualquer banco: lock pessimista
protege linhas que existem. Para serializar a "primeira vez", é preciso criar a linha antes (upsert)
ou usar um lock que não depende de linha, como `pg_advisory_xact_lock`.

**E quem tenta uma senha em mil CPFs? (P10).** O bloqueio por CPF não vê esse ataque: cada CPF leva uma
tentativa só. Por isso cada endereço de origem também tem um orçamento: 20 tentativas em qualquer janela
de 15 minutos, somando todos os CPFs. Quem guarda a conta é o Redis, com o `comporta` (o rate limiter do
portfólio, copiado em `libs/comporta`), então o limite vale para todas as instâncias do wallet juntas.

- A tentativa pega a permissão **antes** de olhar a senha. Se só as falhas contassem, seria preciso
  conferir a senha primeiro, e um atacante acima do limite ainda descobriria quando acertou.
- O endereço é o do socket (`getRemoteAddr()`), nunca o `X-Forwarded-For`, que qualquer cliente inventa.
- A resposta é o mesmo `429 too-many-attempts` do bloqueio por CPF, então o app já mostra a espera
  certa. O `detail` diz qual limite foi.
- Redis fora do ar: a tentativa passa (falha aberta) depois de no máximo 200 ms, e o bloqueio por CPF,
  que está no Postgres, continua valendo. A métrica `wallet_sign_in_address_throttle_total` conta
  `allowed`, `denied` e `degraded`.

O `AddressThrottleApiTest` dispara 20 tentativas em paralelo com orçamento 3 e espera exatamente 3 × 401.
Isso só funciona porque o comporta decide cada permissão num script Lua que o Redis roda de uma vez:
ler e incrementar em dois comandos deixaria a rajada passar.

## Transferência Pix

É o mesmo desenho dos pagamentos (ADR 0004), com a própria linha de `pix_transfer` fazendo o papel
da operação:

1. Grava a transferência como `PENDING` com a `Idempotency-Key` do app. Um índice único em
   `(holder_id, idempotency_key)`, só para quem não falhou, impede duas transferências com a mesma
   chave. Mesma chave e mesmo pedido devolvem a transferência que já existe; mesma chave com outro
   valor dá `409`.
2. Lança no ledger com a chave `wallet:transfer:<id>`: débito na carteira de quem envia, crédito na
   de quem recebe.
3. Marca `COMPLETED` com o id do lançamento.

Ledger fora do ar no passo 2: o app recebe `503` com `Retry-After: 2` e a transferência fica
`PENDING`. O app repete com a mesma chave e termina a mesma transferência; se ninguém repetir, o
`PendingTransferResumer` termina sozinho depois de 10 segundos. Como a chave no ledger é o id da
transferência, o dinheiro mexe uma vez só, mesmo que a primeira chamada tenha chegado ao ledger.

Saldo insuficiente marca `FAILED` e libera a chave: depois de um depósito, a mesma chave é avaliada
de novo.

**Por que existe um "lease".** Só quem pega o lease (30 segundos, coluna `lease_until`) chama o
ledger. Sem isso, dois toques no "Enviar" com a mesma chave poderiam chamar o ledger juntos: um
recebe "saldo insuficiente", o outro passa porque chegou dinheiro no meio. A transferência ficaria
`FAILED` aqui com o dinheiro movido lá. Quem não pega o lease espera até 10 segundos pelo resultado
de quem pegou e devolve a mesma transferência.

**Transferências em paralelo.** Dez Pix de R$ 200 saindo ao mesmo tempo de uma carteira com R$ 1.000:
o ledger trava a linha da conta de quem envia (ADR 0002), então exatamente cinco passam e o saldo
termina em zero. O wallet não confere saldo; quem decide é o ledger.

## Extrato

A carteira é uma conta de passivo (`LIABILITY`) no ledger: o banco deve aquele dinheiro ao cliente.
Por isso `CREDIT` é dinheiro entrando e `DEBIT` é dinheiro saindo. O extrato pega a página de
lançamentos do ledger e procura transferências concluídas com aquele `entryId`: se achar, a linha
vira `Pix sent` ou `Pix received` com o nome da outra pessoa; se não, mostra a descrição do ledger
(por exemplo, "Sample opening deposit"). A paginação usa o cursor do próprio ledger (`nextBefore`,
o número de sequência do último lançamento da página).

## Copia e cola

- `POST /pix/codes` gera um BR Code estático para uma chave do próprio correntista (por padrão a
  chave aleatória), com valor ou sem (quem paga escolhe).
- `POST /pix/codes/read` lê um código colado: confere a estrutura e o CRC (`libs/pix`, compartilhada
  com pagamentos) e procura o dono da chave. Código quebrado ou com CRC errado dá
  `422 invalid-pix-code`; chave que nenhum correntista tem dá `404 pix-key-not-found`. Nunca vira
  transferência. Se a chave é a do serviço de pagamentos, o código é uma cobrança de lojista e a
  resposta vem com `kind: CHARGE` (próxima seção).

## Pagar a cobrança de um lojista (E1, ADR 0019)

O checkout do Balaio mostra um código Pix gerado pelo serviço de pagamentos: um BR Code dinâmico
com a chave de recebimento do sandbox (a mesma para todos os lojistas) e o `txid` da cobrança.
Antes, só o "banco do sandbox" (`POST /sandbox/pix/{txid}/pay`) pagava essa cobrança. Agora o
correntista paga pela carteira.

Quem é dono de quê:

- O **pagamentos** é dono da cobrança, da máquina de estados e dos eventos. A operação
  `PIX_SETTLEMENT`, a mesma que o banco do sandbox cria, ganhou um pagador opcional
  (`payer_account_id` e `payer_reference`). Com pagador, o lançamento no ledger debita a carteira
  dele em vez da conta de compensação do Pix. É um lançamento só: débito na carteira, crédito no
  lojista, chave `payments:<id da operação>`. A cobrança vira `PAID` pelo mesmo `OperationCompleter`,
  então o `payment.captured` vai para a outbox e os webhooks disparam como em qualquer Pix.
- A **carteira** é dona do correntista, da sessão e da `Idempotency-Key`. Ela guarda uma linha em
  `pix_charge_payment` por pedido, no mesmo esquema das transferências (ADR 0011): reserva
  `PENDING`, lease de 30 s, chamada, `COMPLETED` com o id do lançamento.

As duas conversam pelo "trilho da carteira" (`/wallet-rail/...`), uma API interna do pagamentos
protegida por um token compartilhado (`X-Wallet-Rail-Token`). Sem token configurado ela não existe
(`404`). O token importa porque o pagamentos é o serviço exposto aos lojistas: quem chamasse o
trilho poderia debitar qualquer carteira. O trilho fica fora do documento OpenAPI, que é o contrato
com os lojistas e com os SDKs.

Como fica correto:

- **Dois pagando a mesma cobrança.** O pagamentos trava a linha do pagamento (`FOR UPDATE`). O
  primeiro cria a operação; o segundo encontra a operação pendente de outro pagador e recebe
  `409 charge-payment-in-progress`, ou a cobrança já paga e recebe `409 charge-already-paid`.
  Só uma carteira é debitada (`WalletRailConcurrencyTest`, com oito carteiras de verdade).
- **Retentativa e resposta perdida.** A carteira manda a referência
  `wallet:charge-payment:<id da linha>`. O pagamentos retoma ou repete a operação com a mesma
  referência, então uma resposta perdida no caminho não paga duas vezes. Se o pagamentos está fora,
  a carteira responde `503 payments-unavailable` e deixa a linha `PENDING`; a mesma chave ou o
  `PendingChargePaymentResumer` terminam o pagamento.
- **A própria operação sendo postada por outro.** Se o resumer do pagamentos está com o lease da
  operação daquela referência, a resposta é `503 settlement-pending`, não `409`. Um `409` faria a
  carteira marcar a linha como `FAILED` enquanto o dinheiro ainda pode sair. Com `503`, ela tenta
  de novo.
- **Saldo insuficiente.** O ledger recusa, a operação falha, a cobrança continua `PENDING` (outra
  pessoa pode pagar) e a chave da carteira é liberada.
- **Valor.** Vem sempre do pagamentos, nunca do texto colado.

No extrato, a linha cujo lançamento é de um pagamento concluído aparece como `CHARGE_PAID`,
"Pix payment", com o nome do lojista.

## Estorno de uma cobrança paga pela carteira (E2, ADR 0020)

Quando o lojista estorna uma cobrança paga pela carteira, o dinheiro volta para a carteira de quem
pagou, não para a conta de compensação do Pix.

- Na hora de reservar o estorno, com a linha do pagamento travada, o pagamentos lê o
  `PIX_SETTLEMENT` concluído. Se ele tem pagador, a operação `REFUND` nasce com o mesmo
  `payer_account_id`. O `OperationCompleter` já usa esse campo como o outro lado do lançamento:
  débito no lojista, crédito na carteira.
- O estorno não leva `payer_reference`. A referência identifica uma tentativa de pagamento, e o
  trilho retoma ou repete pagamentos por ela; sem ela, uma retentativa do trilho nunca pega um
  estorno. Uma constraint (V12) garante isso no banco.
- Estornos parciais creditam a carteira cada um, e a soma continua limitada ao valor pago.
- Se o lojista não tem saldo, a resposta é `422 insufficient-balance` com a mensagem do lojista, não
  a do pagador: só a liquidação debita o pagador.
- A descrição do lançamento é `Refund from <lojista>`. O extrato da carteira mostra lançamentos que
  ela não conhece com a descrição como título, então a linha aparece como entrada, "Refund from
  Padaria Central (sample)", sem mudança na carteira nem no app.

Cartão e Pix pago pelo banco do sandbox não têm pagador e continuam creditando as contas de
compensação. Os testes estão em `WalletRefundApiTest` (pagamentos) e `StatementApiTest` (carteira).

## Relatórios e exportação em CSV (P13, ADR 0022)

A página **Reports** do painel mostra um período (últimos 7, 30 ou 90 dias, ou qualquer intervalo de
até 92 dias). Ela lê `GET /payments/report`, que faz duas consultas com `GROUP BY` e junta o resultado
em Java:

- os pagamentos **criados** no período, agrupados por dia local, método, recusado ou não e motivo da
  recusa (usa o índice `payment_merchant_recent`);
- as operações que **deram certo** no período (captura, liquidação Pix, estorno), agrupadas por dia
  local, método e tipo (usa o índice parcial `payment_operation_succeeded_completed`).

A regra é a mesma do resumo do dia: quantidade conta pela criação, dinheiro conta pelo momento em que
moveu. Um cartão autorizado na segunda e capturado na terça conta como pagamento na segunda e como
dinheiro recebido na terça.

**Dia local.** O painel manda `timeZone=America/Sao_Paulo` e o Postgres agrupa com `AT TIME ZONE`. Uma
captura às 01:30 UTC do dia 3 é 22:30 do dia 2 em São Paulo e cai no dia 2. Só nomes de região são
aceitos: o Postgres lê um deslocamento solto como `+03:00` com o sinal invertido (padrão POSIX), e o
relatório ficaria seis horas errado sem ninguém perceber. Todo dia do período aparece, com zero quando
nada aconteceu, para o gráfico não ligar dois dias por cima de um buraco.

**Filtros e CSV.** `GET /payments` aceita `from`, `to`, `method` e `status`. O status é o que a API
mostra: `EXPIRED` acha cobranças Pix guardadas como `PENDING` mas vencidas, e `PENDING` deixa essas de
fora. `GET /payments/export` devolve a mesma lista filtrada em CSV. Ele lê páginas de 500 com a mesma
consulta da lista (cursor `(created_at, id)`) e escreve cada página antes de ler a próxima, então não
fica transação aberta enquanto o cliente baixa devagar, e a memória não cresce com o tamanho do
arquivo. Texto do lojista que começa com `=`, `+`, `-` ou `@` ganha um `'` na frente, para a planilha
mostrar o texto em vez de executar uma fórmula.

No painel, os filtros ficam na URL (formulário `GET`): o link **Export CSV** carrega os mesmos filtros,
e a rota `/payments/export` do Next repassa o corpo da API em streaming, colocando o token da sessão no
servidor.

**Tema escuro.** O seletor na barra lateral (Sistema, Claro, Escuro) vem do Trama 0.3.0. A escolha fica
no `localStorage`; um script pequeno no `<head>` aplica antes da primeira pintura, para a página não
piscar clara.

## Histórico de exemplo e CSV no padrão brasileiro (P13b, ADR 0024)

Uma stack nova tinha só os pagamentos feitos na hora, e o Reports mostrava uma barra e uma linha vazia.
Agora o compose gera, na primeira subida, de 30 a 90 dias de pagamentos **de exemplo** para a Padaria
Central, com o selo "Sample data" no painel.

**Como o passado entra no razão.** Pagamento pela API sempre nasce com a data de hoje, e o razão grava
`now()` em todo lançamento. O razão passou a aceitar `occurredAt` em `POST /journal-entries`, mas só com
`LEDGER_BACKDATED_ENTRIES=true` (o compose liga; o padrão é desligado, e aí o campo dá `422`). Data no
futuro é sempre recusada. A coluna nova `recorded_at` guarda quando a linha foi escrita de verdade, e o
`occurredAt` entra na impressão digital da idempotência: repetir a chave com outra data é conflito.

**O gerador.** `SampleHistoryPlan` é uma função pura de `seed` para pagamentos: volume por dia com
padrão de semana (sexta e sábado cheios, domingo fraco), crescimento leve ao longo do período, Pix e
cartão, recusas com motivo, Pix que venceu sem pagar, alguns estornos. Tudo em centavos inteiros. Os ids
saem do `seed`, então uma geração interrompida (razão fora do ar) retoma com o mesmo `seed`: o razão
devolve os lançamentos que já tinha e os inserts ignoram as linhas existentes.

**Por que só antes do primeiro pagamento.** Se o lojista já tem pagamentos, `POST /sample-history`
devolve `409`. Lançamentos com data antiga escritos depois dos de hoje deixariam o extrato fora de ordem.

**Por que sem webhooks.** Histórico não é novidade. O endpoint do lojista não deve receber centenas de
`payment.*` de coisas que não aconteceram.

**Reproduzir.** O `seed` sai no log do payments e no selo do painel. `VINTEM_SAMPLE_HISTORY_SEED=<seed>`
com volume novo gera o mesmo histórico (terminando ontem; em outro dia as datas andam). `PAYMENTS_SAMPLE_HISTORY_MERCHANT=` sobe sem histórico.

**CSV no padrão brasileiro.** A planilha em português abre o arquivo já em colunas: `;` entre os campos,
valor com vírgula decimal e sem separador de milhar (`1234,50`), data como `dd/mm/aaaa hh:mm:ss` no fuso
pedido (`timeZone`, padrão `America/Sao_Paulo`). Campo com `;`, aspas ou quebra de linha vai entre aspas;
vírgula sozinha não precisa mais. O BOM e a proteção contra fórmula continuam.

## O app (`apps/mobile`, U5)

O app usa o Urdume, o kit Flutter do portfólio, e não tem mais tema nem widgets próprios. O
Urdume fica copiado em `apps/mobile/packages/urdume`, preso a um commit. O repositório dele é
privado, e o CI do Vintém não consegue baixar uma dependência git privada sem um segredo (ADR
0014).

Depois do login, uma "casca" (`AccountShell`) tem três abas: Início, Extrato e Chaves. Um só
`AccountModel` carrega saldo, extrato e Pix pendentes para todas elas. As abas ficam num
`IndexedStack`, então trocar de aba não recarrega nada e não perde as páginas do extrato. No
celular a navegação fica embaixo; a partir de 840 px ela vira um trilho lateral com a marca.

O envio de Pix mostra em que passo a pessoa está (destinatário → valor → comprovante). O leitor
de tela ouve uma frase só: "Step 2 of 3: Amount". O comprovante mostra um ícone e um selo de
status ("Completed" ou "Processing"), e o texto continua dizendo o que aconteceu.

## Perguntas que costumam aparecer

**Por que não deixar o app falar direto com o ledger?** O ledger não sabe quem pode mexer em qual
conta. Qualquer cliente poderia debitar qualquer carteira. O wallet é quem liga a sessão ao
correntista e o correntista à conta.

**Por que mostrar o CPF mascarado na busca da chave?** Para quem envia conferir que é a pessoa
certa sem expor o documento inteiro, como os bancos fazem: `***.444.777-**`.

**O app no navegador consegue ler um 401?** Consegue porque o CORS é um filtro de servlet que roda
antes do filtro de sessão. Se o CORS ficasse só no Spring MVC, a resposta 401 sairia sem os headers
de CORS e o navegador esconderia o erro do app, que não saberia que a sessão acabou.
