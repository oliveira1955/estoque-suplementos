# API HTTP — mesma origem da interface

Autenticação por sessão. Primeiro `GET /api/csrf`; envie o token retornado no cabeçalho `X-CSRF-TOKEN` em POST. Faça login por `POST /api/login` com `application/x-www-form-urlencoded` (`username`, `password`); conserve o cookie e consulte `/api/csrf` novamente após autenticar. Logout: `POST /api/logout` com CSRF.

| Método / caminho | Acesso | Função |
| --- | --- | --- |
| GET /api/me | Autenticado | Conta atual, nome, área, e-mail, foto, papel e proporção dos pontos |
| GET /api/products | Autenticado | Catálogo, preço e saldo válido; sem custo |
| POST /api/products | ADMIN | Criar produto |
| GET /api/lots | ADMIN | Lotes e custos |
| POST /api/receipts | ADMIN | Entrada de lote |
| POST /api/adjustments | ADMIN | Ajuste com motivo |
| GET /api/customers?cpf=... | Autenticado | Até 200 clientes, ou busca exata por CPF; respostas mascaradas |
| POST /api/customers | Autenticado | Cadastrar cliente |
| GET /api/sales | Autenticado | Últimas 100 vendas; vendedor vê as próprias |
| POST /api/sales | Autenticado | Confirmar venda idempotente |
| POST /api/sales/{id}/cancel | ADMIN | Cancelar e devolver itens/pontos |
| GET /api/movements | ADMIN | Últimas 200 movimentações |
| GET /api/dashboard?from=AAAA-MM-DD&to=AAAA-MM-DD | ADMIN | Indicadores e série diária |
| GET /api/users | ADMIN | Consultar perfis da equipe sem credenciais |
| POST /api/users | ADMIN | Criar conta individual com dados do perfil |
| GET /api/events | Autenticado | SSE: ready, stock e heartbeat |
| GET /actuator/health | Público | Saúde, sem detalhes internos |

## Corpos de requisição

```json
// POST /api/products
{"sku":"WHEY-CHOC-900","name":"Whey protein","brand":"Marca exemplo","variant":"Chocolate 900g","price":149.90,"minStock":5}
```

```json
// POST /api/receipts — novo lote único por produto
{"productId":"UUID","code":"LOTE-001","expiresOn":"2028-12-31","unitCost":85.50,"quantity":20}
```

```json
// POST /api/adjustments — quantidade é uma diferença, não o saldo final
{"lotId":"UUID","quantity":-1,"reason":"Embalagem avariada"}
```

```json
// POST /api/customers — CPF com ou sem pontuação; exige dígitos verificadores válidos
{"name":"Cliente de teste","cpf":"CPF_VALIDO"}
```

```json
// POST /api/sales — mantenha requestKey e conteúdo em retries
{"requestKey":"UUID_UNICO_DA_TENTATIVA","customerId":null,"paymentMethod":"PIX","items":[{"productId":"UUID","quantity":2}]}
```

Pagamento: PIX, CASH, CREDIT ou DEBIT. O preço e o custo são calculados no servidor, não enviados pelo navegador.

```json
// POST /api/users
{"username":"vendedor.nome","password":"SENHA_COM_12_A_72_CARACTERES","role":"SELLER","name":"Nome da pessoa","email":"vendas@example.com","department":"Vendas"}
```

Papéis: ADMIN, MANAGER ou SELLER. Nome, e-mail e área são opcionais na API para preservar clientes existentes. Sucesso de criação: 201. Ajuste/cancelamento: 204. Erros de negócio/validação: 400; sessão ausente: 401; permissão/CSRF: 403; ausente: 404; conflito de estoque/duplicidade: 409. Erros da API de negócio usam `message`, e validação pode incluir `fields`. Não exponha mensagens SQL ou pilhas de erro ao cliente.

Esta documentação é textual; Swagger/OpenAPI automatizado ainda não foi integrado.

## Extensões de suplementos e fidelidade (V2)

ADMIN e MANAGER podem gerenciar operação; somente ADMIN cria acessos. `MANAGER` agora é um perfil aceito em POST /api/users. SELLER continua limitado a próprias vendas e caixas. GET /api/me traz `owner` (administrador) e `admin` (gestão: administrador ou gerente).

| Método / caminho | Acesso | Função |
| --- | --- | --- |
| GET /api/settings | Autenticado | Regras da loja |
| PUT /api/settings | Gestão | Alterar pontuação, validade, janelas, promoções, base, limites, margem, indicação e revisão |
| GET, POST /api/suppliers | Gestão | Fornecedores e prazo de entrega |
| PUT /api/products/{id}/details | Gestão | Classificação, código de barras, fornecedor, pontuação, promoção, tipo/ativação e componentes |
| GET /api/products/{id}/components | Autenticado | Composição do kit |
| GET, POST /api/category-rules | Leitura autenticada; escrita gestão | Pontuação por categoria |
| GET, POST /api/rewards | Leitura autenticada; escrita gestão | Recompensas; vendedor só lista ativas |
| PUT /api/rewards/{id}/active?active=... | Gestão | Ativar/pausar |
| GET, POST /api/campaigns | Gestão | Campanhas por produto |
| PUT /api/campaigns/{id}/active?active=... | Gestão | Ativar/pausar campanha |
| GET /api/customers/{id}/account | Autenticado | Saldo, pendência, extrato, expiração, compras, preferências e resgates |
| PUT /api/customers/{id}/contact | Autenticado | Contato/consentimento |
| POST /api/customers/{id}/card?rotate=false | Autenticado | Criar/obter token; rotate=true invalida anterior |
| GET /api/public/cards/{token} | Portador do link | Saldo/extrato/recompensas públicos, sem dados pessoais completos |
| GET /api/public/cards/{token}/qr | Portador do link | PNG do QR Code para PUBLIC_ORIGIN/card.html#token |
| GET /api/sales/{id} | Gestão ou vendedor da venda | Linhas, devoluções e trocas vinculadas, custos só para gestão |
| POST /api/sales/{id}/returns | Gestão | Devolução parcial idempotente |
| POST /api/sales/{id}/exchanges | Gestão | Troca idempotente com devolução e reposição na mesma transação |
| GET /api/cash | Autenticado | Próprios caixas; gestão lista todos |
| POST /api/cash/open | Autenticado | Abrir caixa do operador |
| POST /api/cash/{id}/close | Responsável do caixa | Conferir e encerrar |
| GET /api/inventory | Gestão | Reposição, cobertura, ruptura, estagnação e alertas |
| POST /api/inventory/count | Gestão | Contagem com comparação do saldo esperado |
| GET /api/lots/{id}/trace | Gestão | Clientes/vendas do lote, CPF mascarado, contato só se autorizado |
| GET /api/reports?from=...&to=... | Gestão | Margens, perdas, pontos e frequência |
| GET /api/opportunities | Gestão | Sugestões de campanhas e lembretes internos |
| GET /api/audit | Gestão | Últimas 300 alterações |

Os corpos JSON usam camelCase; respostas de consultas usam snake_case. Configurações completas e DTOs validados estão em `MarketRequests.java`. Modificações PUT também exigem CSRF.

Campos adicionais compatíveis com V1:

- Receipt: `supplierId` opcional (usa fornecedor do produto quando omitido).
- Customer: `contact`, `contactConsent` (padrão false), `referrerId` opcionais.
- Sale: `rewardId` opcional. Uma recompensa por compra, sempre com cliente.
- Adjustment: `kind`: COUNT, LOSS, DAMAGE, SAMPLE, RETURN ou EXPIRED (padrão COUNT). Perda/avaria/amostra/vencimento só aceitam saída negativa.

```json
// PUT /api/products/{id}/details
{"category":"Proteínas","flavor":"Chocolate","weightLabel":"900g","presentation":"Pó","barcode":"7890000000000","supplierId":null,"leadDays":7,"pointsRate":null,"promoPrice":null,"kind":"SINGLE","active":true,"components":[]}
```

Kit: kind=KIT e components=[{"productId":"UUID","quantity":1},...]. Produto com lotes ou usado como componente não pode ser convertido para kit; kits não podem conter kits.

```json
// POST /api/rewards
{"name":"R$ 15 de desconto","kind":"DISCOUNT","pointsCost":500,"discountValue":15,"productId":null,"minSpend":75,"active":true}
```

PRODUCT/GIFT exigem productId; desconto exige discountValue. Benefícios são snapshots no resgate.

```json
// POST /api/sales/{id}/returns
{"requestKey":"UUID_UNICO_DA_TENTATIVA","reason":"Cliente devolveu produto lacrado","restock":true,"items":[{"lineId":"UUID_DA_LINHA_COMERCIAL","quantity":1}]}
```

```json
// POST /api/sales/{id}/exchanges
{"requestKey":"UUID_UNICO_DA_TENTATIVA","reason":"Cliente pediu outro sabor","restock":true,"returnedItems":[{"lineId":"UUID_DA_LINHA_COMERCIAL","quantity":1}],"replacementItems":[{"productId":"UUID_DA_VARIACAO","quantity":1}],"paymentMethod":"PIX"}
```

A troca retorna `original_sale_id`, `return_id`, `replacement_sale_id`, `refund`, `replacement_total` e `difference`. A diferença é o valor da reposição menos o reembolso. Reenvie a mesma chave e o mesmo conteúdo para recuperar a operação confirmada após uma falha de rede.

Em relatórios, `period_repeat` traz `buyers` e `repeat_buyers` para o período selecionado. Os campos anteriores de frequência ainda representam o histórico completo.

```json
// POST /api/inventory/count
{"lotId":"UUID","expectedQuantity":10,"countedQuantity":9,"reason":"Conferência física de estoque"}
```

```json
// POST /api/cash/open, e POST /api/cash/{id}/close respectivamente
{"openingCash":100}
{"countedCash":250}
```

As instruções da seção V1 que restringem operação a ADMIN passam a incluir MANAGER. Caixa em dinheiro exige sessão aberta; troca é composta por devolução e nova venda. Token de cartão é credencial de leitura: não registre em logs de acesso compartilhados nem use CPF como token.
