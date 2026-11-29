# Como funciona o Vintém (guia de estudo)

Este guia explica o ledger para quem vai defender o projeto numa entrevista. O código está em
`services/ledger`.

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
