# Verificação — 18/11/2026

## Backend e migração

41 testes passaram em H2 e os mesmos 41 passaram em PostgreSQL 16.15, sem falhas nem testes ignorados. Java 21.0.13 / Spring Boot 4.0.9. JAR empacotado com sucesso.

Cobertura:

- Disputa pela última unidade e rollback de venda com vários produtos.
- FEFO, vencidos, custos históricos, kits/componentes e kits vendidos junto com itens avulsos.
- Regras por produto/categoria, promoções, campanhas com margem e limites de recompensa.
- Resgate simultâneo, desconto/produto/brinde e idempotência.
- Devoluções parciais, arredondamento, reintegração/perda e devolução obrigatória do brinde quando aplicável.
- Estorno de pontos já usados, compensação de pendência, expiração, restauração com validade original e combinações de devolução/expiração.
- Indicação premiada e estorno do bônus, consentimento e lembrete com histórico suficiente.
- Caixa, conferência, reembolso após fechamento, contagem física com saldo alterado.
- Reposição por prazo/demanda, janelas de validade, rastreabilidade e CPF mascarado.
- Autenticação, CSRF, vendedor/gerente/administrador e proteção do cartão público/renovação do link.
- Migração V1 → V2 com dados preexistentes, preservando estoque, custo, saldo e pontos distribuídos nas linhas antigas.

## Interface

Chrome headless, com script versionado `scripts/e2e.cjs`, contra banco temporário isolado em memória. Os dados locais existentes em `data/` não foram usados nem alterados pelos testes de interface.

Fluxo aprovado: login, composição de kit, criação de recompensa, leitor por código + Enter, venda com resgate, saldo, QR Code e cartão público em sessão anônima, devolução vinculada, abertura/venda/fechamento de caixa e navegação por reposição/relatórios/campanhas/auditoria. Desktop 1440px e mobile 390px sem overflow horizontal da página.

O script também simula resposta perdida **depois do commit** em venda e devolução: a repetição recupera o resultado sem duplicar. A venda é recuperada após reload com o mesmo requestKey. Sem erros de execução JavaScript ou respostas 5xx no fluxo aprovado; as falhas de rede são injetadas deliberadamente.

JavaScript passou em `node --check`. Servidor e PostgreSQL temporários foram encerrados ao final.

## Limites da verificação

Docker/Compose e a execução no GitHub Actions estão configurados, mas não foram executados nesta máquina. Não houve implantação pública, teste de carga, homologação com os donos, revisão jurídica ou integração de emissão fiscal/pagamentos/mensagens. QR Code externo exige PUBLIC_ORIGIN e aplicação acessível por HTTPS.

## Verificação da V3 — 20/11/2026

- 45 testes passaram em H2 e os mesmos 45 passaram em PostgreSQL 16.15, incluindo a migração de dados existentes até a V3.
- A troca preservou o vínculo entre as duas vendas e a devolução. Repetição da requisição devolveu o resultado original. Falta de reposição deixou os saldos da venda original, estoque e pontos intactos.
- O Chrome validou a troca com dois produtos de reposição, a recuperação após perda de resposta, o histórico e os indicadores de recompra e ruptura. A suíte também validou o fluxo de venda, cartão, devolução e caixa em banco isolado.
- A taxa de recompra excluiu devoluções integrais, reposições de troca e compras anônimas. Compras repetidas no mesmo dia não contaram como recompra.
