# Próximas etapas com a loja

A entrega atual já possui lotes, variações, kits, reposição sugerida, resgate, validade/estorno, cartão digital, devoluções, caixa, campanhas, indicação, relatórios e lembretes internos. Veja [funcionalidades](funcionalidades.md).

Antes de operar:

1. Validar nome/identidade, categorias, fornecedores, estoque inicial e limites de acesso.
2. Aprovar taxas, arredondamento por linha, validade, margem mínima, benefícios, acúmulo com promoção e política de indicação. O exemplo 500 pontos/R$ 15 não é ativado automaticamente.
3. Homologar devoluções de itens lacrados/abertos, trocas, divergências de caixa e compensação de pontos já utilizados.
4. Preparar domínio/HTTPS, PUBLIC_ORIGIN, backups/restauração, senhas, retenção e tratamento de dados pessoais.
5. Medir perdas, ruptura, frequência e margem antes/depois; não atribuir causalidade ao programa sem análise adequada.

Evoluções posteriores: edição do preço-base/SKU, paginação completa/importação, recuperação e desativação de usuários, controle de tentativas de login, emissão fiscal, operadoras de pagamento, taxas/comissões, estoque multiendereço e reservas. Integrações de mensagens dependem de escolha do canal e autorização específica de envio. A troca registra reembolso e reposição em uma transação e calcula a diferença; a liquidação externa fica a cargo do operador.

Para o portfólio, demonstrar os testes de corrida na última unidade e no resgate, rastreabilidade de kit/lote, expiração/estorno, migração V1→V2 e recuperação de resposta perdida. Não declarar métricas de impacto ou capacidade que ainda não foram medidas. OpenAPI, Testcontainers, AWS e observabilidade são evoluções possíveis quando trouxerem benefício concreto.
