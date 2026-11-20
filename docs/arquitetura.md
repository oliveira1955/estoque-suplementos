# Arquitetura e consistência

O navegador acessa uma aplicação Spring Boot com interface, API e SSE na mesma origem. Usuários e negócio ficam no banco: H2 em dev, PostgreSQL em prod. Os serviços se dividem em catálogo, operação de vendas/devoluções, fidelidade, caixa, indicadores e infraestrutura de dados/eventos.

## Transações e concorrência

Vendas, devoluções, regras e mutações da fidelidade adquirem primeiro o registro único de `shop_settings FOR UPDATE`. É uma ordem global de operação **por loja**, que serializa essas transações e evita corridas entre resgate, expiração, indicação e estorno. É uma escolha explícita para uma loja pequena; limita o throughput e deve ser revista com medição antes de grande escala. Não representa uma arquitetura de alto volume.

As alterações físicas bloqueiam também os produtos, em ordem de UUID quando há vários. Contagem compara o saldo observado com o saldo bloqueado antes de aplicar a diferença. Entradas e ajustes adquirem o produto; não adquirem depois a trava global, evitando ordem inversa de bloqueio.

A venda agrega produtos repetidos, expande os kits, aloca lotes por FEFO, verifica regras/margem e grava linhas, itens por lote, saldo, resgate, pontos, indicação e movimento de caixa na mesma transação. Falha em qualquer parte desfaz tudo. Não há reserva de carrinho: o banco decide quem consegue concluir.

Kits só contêm produtos simples; compartilham o mesmo estoque das vendas avulsas. Cada linha comercial e suas alocações são preservadas para devolver os componentes originais, mesmo após mudar a composição futura.

## Idempotência e devoluções

Venda e devolução usam uma chave UUID única e hash do conteúdo/operador. Repetir a chave com o mesmo conteúdo recupera o resultado; outro conteúdo é recusado. A interface preserva tentativas pendentes na sessionStorage e congela o carrinho quando o resultado é incerto. Uma devolução pendente é retomada ao abrir a mesma venda.

O reembolso e a reversão de pontos usam proporção acumulada da linha original; a última devolução absorve diferenças de centavos/pontos. A alocação devolvida não pode exceder a quantidade vendida. Cancelamento é uma devolução de todo o saldo restante. O estoque retorna aos lotes originais apenas quando os itens são aptos para reintegração; os demais geram perdas com custo histórico.

## Fidelidade

`point_grants` guarda origem, saldo e validade de cada crédito. `point_spends` registra de quais créditos saiu cada resgate, em ordem de expiração. `loyalty_entries` guarda o extrato assinado; `redemptions` guarda o benefício e sua proporção recomposta. O saldo disponível e a pendência são mantidos no cliente dentro da mesma transação.

Estornar pontos já utilizados cria pendência quando não há saldo disponível. Novos créditos e restaurações compensam essa pendência primeiro. Créditos já expirados não são cobrados novamente no estorno. Restauração tenta recompor a origem ainda válida e mantém a validade original; não renova pontos expirados. Há testes para estorno parcial antes da expiração, restauração seguida de expiração, dívida e múltiplas devoluções.

A expiração é processada ao consultar saldo/cartão e periodicamente enquanto a aplicação está ativa. Avisos são internos e no cartão; não há integração de mensagens. Taxas, validade, políticas de promoção, base de cálculo e limites são snapshots financeiros no momento da venda/crédito; alterações futuras não recalculam o passado.

## Caixa e indicadores

Movimentos de pagamento e reembolso são eventos imutáveis associados ao caixa aberto do operador. Um fechamento armazena esperado, contado e diferença. Um reembolso depois do fechamento entra em outro caixa; não altera a conferência encerrada. Registrar um meio de pagamento não realiza a transação financeira em uma operadora.

Receita, desconto, preço e custo da venda são snapshots; custos de novas compras não mudam as margens antigas. Relatórios de venda usam a data original e seu saldo após devoluções; movimentos de pontos e perdas usam data de evento. Estoque, saldo e histórico de frequência são posições atuais. Leituras do dashboard têm isolamento padrão, não constituem fechamento contábil imutável.

## Acesso, cartão e privacidade

SELLER vende, cadastra/consulta clientes, acompanha próprias vendas e opera seu caixa. MANAGER gerencia operação, regras, relatórios, lotes, ajustes, campanhas e devoluções. ADMIN também cria acessos. Custos/margens são protegidos no servidor. O extrato e a auditoria registram responsável sem incluir senha ou CPF.

CPF completo permanece no banco, validado e único, mas é mascarado nas consultas. O cartão público usa token criptograficamente aleatório de 256 bits, renovável. Sua resposta exclui CPF, contato, identificador do cliente e histórico de compras; apenas primeiro nome, saldo, extrato e benefícios são públicos a quem possuir o link. Respostas têm no-store; a página usa fragmento de URL, no-referrer e noindex. O QR depende de PUBLIC_ORIGIN configurado corretamente.

Não há criptografia de coluna, fluxo de exclusão/anonimização, política de retenção, recuperação/desativação de conta ou bloqueio por tentativas repetidas. A operação precisa preparar proteção de volumes/backups, HTTPS, gestão de acesso e homologação. Contatos de recompra só entram nas sugestões com autorização registrada. Não há declaração automática de conformidade jurídica.

## Escala e limites

Eventos SSE são publicados depois de commit, sem dados pessoais/custos. O cliente consulta novamente ao reconectar, voltar à aba ou receber evento. A proteção transacional funciona mesmo sem SSE.

Esta versão assume uma loja e uma instância. Broadcast e sessões não são distribuídos; para escalar, avaliar eventos compartilhados e Spring Session, juntamente com revisão da trava global. Não há estoque multiendereço, reserva temporária, emissão fiscal, pagamentos integrados, envio de mensagens, comissão ou integração de compras a fornecedor.
