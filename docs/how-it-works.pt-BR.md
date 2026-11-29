# Como funciona o Vintém (guia de estudo)

Este guia explica o ledger e os pagamentos para quem vai defender o projeto numa entrevista. O código está em
`services/ledger` e `services/payments`.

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

## Estornos em paralelo

Dez estornos de 30 chegando juntos num pagamento capturado de 100: cada um trava a linha do
pagamento, então eles entram em fila. O valor disponível desconta os estornos ainda `PENDING`, e é
isso que impede passar de 100 mesmo com o ledger lento. `LedgerOutageTest.pendingRefundsReserveTheirAmount`
prova: com o ledger fora, três estornos de 30 ficam pendentes e o quarto já é recusado.

## Outbox

Toda mudança de estado grava uma linha em `outbox_event` na mesma transação. O `OutboxRelay` lê as
linhas não publicadas em ordem, manda para o Kafka (chave = id do pagamento, para manter a ordem por
pagamento) e marca como publicadas. Kafka fora do ar: as linhas ficam esperando, com `attempts` e
`last_error`, e saem na ordem quando ele volta. A entrega é "pelo menos uma vez", então quem consome
deduplica pelo header `event-id` (ADR 0005).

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
