# Estoque, fidelidade e recompra — entrega de 18/11/2026

## Onde usar

| Tela | Operações |
| --- | --- |
| Produtos e estoque | Cadastrar produto; editar classificação, sabor, peso, apresentação, código de barras, fornecedor, pontos específicos, promoção e composição do kit em **Detalhes / kit**. Registrar entradas por lote/fornecedor e ajustes com tipo/motivo. |
| Reposição e validade | Sugestão por variação, cobertura em dias, risco de ruptura, produtos parados, alertas de vencimento e rastreabilidade do lote. Cadastro de fornecedores e contagem física com verificação do saldo. |
| Nova venda | Leitor de código de barras em modo teclado (código + Enter), cliente opcional, meio de pagamento e uma recompensa. Preço e saldo são conferidos pelo servidor. |
| Clientes e fidelidade | Cadastro, indicação, conta, extrato, compras, preferências, benefícios utilizados, consentimento para contato e cartão digital/QR. |
| Programa de fidelidade | Regras gerais, pontuação por categoria, recompensas de desconto/produto/brinde e ativação/pausa. |
| Vendas | Detalhes, devolução parcial por linha, cancelamento e troca com itens de reposição vinculados à venda original. |
| Caixa | Abertura por operador, movimento por meio de pagamento, conferência, fechamento e diferença. |
| Relatórios | Receita e margem após benefícios/devoluções, custos, perdas por tipo, pontos emitidos/resgatados/estornados/expirados, saldo atual e frequência de compra. |
| Campanhas e recompra | Sugestões para produtos parados/próximos da validade, campanhas de pontos com margem mínima e lembretes internos apenas para contatos autorizados. |
| Auditoria | Alterações de regras, recompensas, campanhas, ajustes, vendas, devoluções e caixa. Movimentações de pontos têm extrato próprio com responsável. |

## Regras iniciais, editáveis na loja

- Regra geral: 1 ponto por R$ 1; validade de 365 dias; aviso de expiração em 30 dias.
- Prioridade: pontos do produto > categoria > regra geral. Multiplica-se pela melhor campanha elegível, sem somar campanhas.
- Pontos sobre o valor pago após desconto de recompensa (NET). É possível escolher GROSS, antes desse desconto. O preço promocional já é considerado em ambas as bases.
- Frações são descartadas **por linha comercial**, depois de aplicar a taxa e o multiplicador. Não há pontos em produto/brinde resgatado.
- Promoções pontuam inicialmente, mas não acumulam recompensa. Ambas as regras são configuráveis.
- Uma recompensa por venda; desconto máximo inicial de 20%; margem bruta mínima inicial de 0%. A loja deve definir seus valores reais. Nenhuma recompensa monetária é ativada automaticamente.
- Campanhas só multiplicam pontos se a margem daquela linha, após desconto e custo do lote, atingir o maior piso entre campanha e loja. Produtos vencidos continuam bloqueados.
- Alertas de lotes em 90, 60 e 30 dias, configuráveis. Os pontos e os lotes deixam de ser utilizáveis no início da data de vencimento, no fuso America/Sao_Paulo.
- Indicação fica desativada com bônus zero. Quando configurada, concede um bônus ao indicador na primeira compra que atinge o mínimo, sem duplicar bônus ativo para o mesmo indicado. Devolver essa compra abaixo do mínimo estorna o bônus. Não há autoindicação nem cadastro público.

A variável POINTS_PER_REAL serve para inicializar a taxa geral na primeira execução da nova versão. Depois disso, edite a regra na interface. Alterações de taxa/validade não reescrevem créditos e vendas anteriores.

## Devoluções e benefícios

Dinheiro devolvido corresponde ao valor efetivamente pago, com diferenças de centavos compensadas na última devolução. Os pontos concedidos são estornados proporcionalmente à quantidade da linha devolvida. Pontos usados em desconto são recompostos proporcionalmente ao valor bruto devolvido; no produto/brinde, somente após a devolução desse benefício. Pontos recompostos conservam a data de validade original, inclusive quando já expiraram.

Se os pontos de uma compra já foram usados, devolvê-la pode gerar uma **pendência de pontos**. O saldo disponível não fica negativo; novos créditos compensam a pendência antes de serem liberados. A devolução não é bloqueada por isso, e o extrato registra os eventos.

Para receber reembolso completo de uma compra com brinde, o brinde também precisa ser devolvido. Se uma devolução parcial derrubar o valor mínimo do benefício, inclua o produto/brinde na mesma operação. Itens não aptos para revenda podem ser devolvidos sem reintegração: seu custo vai para o relatório de perdas. Itens reintegrados voltam ao lote original, mas permanecem bloqueados se a validade já venceu.

A API e a interface reutilizam chaves nas tentativas de venda/devolução para evitar duplicação após falhas de conexão. O navegador guarda uma tentativa pendente durante a sessão; reabra a mesma venda para recuperar uma devolução pendente. Não registre uma operação nova se o resultado da anterior ainda estiver incerto.

Em **Vendas → Detalhes → Operação → Troca**, informe os itens devolvidos, os produtos de reposição e o pagamento da reposição. A aplicação revalida estoque e validade antes de confirmar o conjunto. A devolução estorna os pontos e benefícios da venda original e a reposição aplica a regra de pontos vigente para o mesmo cliente. Se qualquer etapa falhar, nenhuma alteração da troca fica gravada. O histórico mostra o reembolso, o valor da reposição e a diferença. Uma nova tentativa com a mesma chave recupera o resultado já confirmado.

## Kits e compras sugeridas

Kits contêm produtos simples e não recebem lotes próprios. A disponibilidade é o menor saldo de componente dividido pela quantidade necessária. Não há kit dentro de kit. Cada venda registra a composição e os lotes utilizados; mudar a composição futura não modifica uma devolução antiga.

Sugestão de compra = máximo entre zero e (meta − saldo disponível). Meta = maior entre estoque mínimo e teto de `(unidades líquidas vendidas em 30 dias × (prazo do fornecedor + dias de revisão)) / 30`. A compra sugerida não é um pedido automático. Histórico curto, sazonalidade, campanhas e vendas futuras precisam de análise humana.

## Cartão digital e comunicação

O cartão usa um token aleatório de 256 bits, independente do CPF. O cliente pode consultar saldo, expiração, extrato e benefícios sem login ou instalação. Somente o primeiro nome é mostrado; CPF, contato e histórico de compras não são públicos. A loja pode renovar o link e invalidar o anterior.

O link é uma credencial de leitura: compartilhe apenas com o cliente. Configure **PUBLIC_ORIGIN** com a URL HTTPS pública antes de distribuir QR Codes; localhost só funciona na própria máquina. O cartão exige aplicação disponível na rede, não funciona offline.

Lembretes são sugestões internas calculadas por pelo menos duas compras em dias distintos. Aparecem apenas com contato e autorização registrados. **Não há envio automático por WhatsApp, SMS ou e-mail.** Os alertas de pontos aparecem no cartão e na conta; os de validade e estoque aparecem nas telas de gestão.

## Caixa e relatórios

Dinheiro exige caixa aberto do operador. Pix e cartões podem ser registrados sem caixa; quando houver caixa aberto, também entram nele. O fechamento não processa pagamento nem estorno em operadoras. Devolução de dinheiro após um fechamento exige outro caixa aberto; o fechamento anterior é preservado.

Margem bruta inclui desconto, preço promocional, custo dos lotes e produtos/brindes resgatados. Não inclui frete, taxas, impostos, comissão ou despesas fixas. Não é lucro líquido. Relatórios por período de venda refletem suas devoluções posteriores na data original; perdas e movimentos de pontos têm seus próprios períodos de evento. Saldo de pontos e estoque são posições atuais. Frequência/inatividade usam o histórico completo.

Os relatórios descrevem compras identificadas e anônimas sem atribuir causalidade ao programa de fidelidade. Não estimam retorno financeiro automático dos pontos.

A taxa de recompra usa os clientes identificados que fizeram uma compra válida no período e que já haviam comprado em outro dia até o fim do intervalo. Compras integralmente devolvidas e vendas de reposição vinculadas ficam fora dessa taxa. O detalhamento de frequência e inatividade mantém o histórico completo.
