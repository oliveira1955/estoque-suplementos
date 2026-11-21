# Essencial — estoque e fidelidade para suplementos

Aplicação Java 21 / Spring Boot para reduzir perdas por validade, repor cada variação e acompanhar a recompra com margem. **Essencial é uma marca provisória**; a identidade pode ser substituída depois.

## Funcionalidades

- Variações por SKU/código de barras, marca, categoria, sabor, peso, apresentação e fornecedor.
- Lotes, custo e validade, saída FEFO, alertas 90/60/30 configuráveis e bloqueio por vencimento.
- Contagem física, ajustes classificados, sugestão de reposição por demanda/prazo e kits com baixa dos componentes.
- Venda por leitor em modo teclado, pagamento registrado e estoque compartilhado via SSE.
- Clientes CPF, pontos por produto/categoria, validade, extrato e cartão digital por link/QR Code.
- Resgate em desconto, produto ou brinde, limites e margem mínima; estornos, devoluções parciais e trocas vinculadas à venda original.
- Indicação premiada, campanhas de pontos com piso de margem e lembretes internos mediante autorização.
- Caixa por operador, conferência e fechamento, perfis vendedor/gerente/administrador e auditoria.
- Indicadores de margem, faturamento, perdas, pontos, reposição e frequência de compra.

As regras detalhadas, limites e localização de cada função estão no [guia de funcionalidades](docs/funcionalidades.md).

## Executar localmente

Com JDK 21 configurado:

```bash
./mvnw spring-boot:run
```

Abra <http://localhost:8080>. O Maven Wrapper baixa o Maven. O perfil padrão `dev` usa H2 persistente em `./data/estoque`.

| Usuário local | Senha local | Perfil |
| --- | --- | --- |
| admin | admin-local-123 | Administrador |
| vendedor | vendedor-local-123 | Vendedor |

Gerentes e outros usuários individuais são criados em **Acessos**, por um administrador. Use apenas dados fictícios no perfil dev. Para reiniciar a demonstração, pare a aplicação e remova `data/` (apaga os dados locais).

Nesta máquina foi preparado um JDK temporário. Enquanto existir:

```bash
JAVA_HOME=/tmp/portfolio-toolchain/jdk-21.0.13+9 ./mvnw spring-boot:run
```

Para uso permanente, instale um JDK 21. O projeto não depende de `/tmp`.

## Demonstração com dados fictícios

Use um banco local separado para carregar a demonstração:

```bash
SPRING_DATASOURCE_URL='jdbc:h2:file:./data/estoque-demo;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH' \
./mvnw spring-boot:run -Dspring-boot.run.arguments=--app.demo-data=true
```

| Usuário | Senha local | Perfil |
| --- | --- | --- |
| `admin` | `admin-local-123` | Marina Nogueira · Administradora |
| `gerente` | `gerente-demo-2026` | Rafael Monteiro · Gerente |
| `vendedor` | `vendedor-local-123` | Bianca Torres · Vendedora |

**Meu perfil** mostra os dados da conta atual. **Acessos**, exclusivo do administrador, mostra a equipe. A carga inclui 18 itens de catálogo, 15 compras e 15 clientes com pontos. Retratos e cadastros são fictícios, e os códigos com prefixo `DEMO-` são para testes de caixa. A carga só roda com o perfil `dev` e a opção explícita, uma vez por banco. O banco local padrão permanece em `./data/estoque`.

## PostgreSQL e Docker

```bash
cp .env.example .env
# Preencha DB_PASSWORD e ADMIN_PASSWORD (pelo menos 12 caracteres).
docker compose up --build
```

O Compose usa PostgreSQL 16, volume persistente e perfil `prod`. Somente o administrador é criado inicialmente. O banco não publica porta; a aplicação fica em `127.0.0.1:8080`.

COOKIE_SECURE=false permite testar HTTP local. Em produção, use HTTPS e COOKIE_SECURE=true. Configure PUBLIC_ORIGIN com a URL HTTPS pública para o QR Code funcionar no celular do cliente; localhost só funciona na própria máquina.

ADMIN_PASSWORD e SELLER_PASSWORD só cadastram usuários ausentes; alterar a variável não troca senhas já persistidas. POINTS_PER_REAL inicializa a regra geral uma vez; depois use **Programa de fidelidade**.

## Atualização dos dados existentes

Flyway aplica as migrações pendentes ao iniciar. A V2 preserva produtos, lotes, custos, vendas, usuários e saldos existentes e prepara vendas antigas para devoluções. Os pontos anteriores recebem validade de 365 dias a partir da migração. A V3 acrescenta o vínculo entre venda original, devolução e venda de reposição. A V4 adiciona os dados de perfil da equipe.

Antes de atualizar uma instalação operacional, faça backup com a aplicação parada e valide a restauração. Não edite migrations já aplicadas. A atualização de dados da V1 até a versão atual é coberta por teste em H2 e PostgreSQL.

## Testes

```bash
./mvnw verify
```

Usa H2 isolado. Para testar em um PostgreSQL dedicado:

```bash
TEST_DATABASE_URL=jdbc:postgresql://localhost:5432/estoque_test \
TEST_DATABASE_USER=estoque TEST_DATABASE_PASSWORD=sua_senha ./mvnw verify
```

**Nunca use o banco operacional nesses testes:** a suíte limpa as tabelas de negócio do banco de teste.

Interface, com Node 20+ e Chrome disponíveis, contra uma instância dev isolada com banco temporário:

```bash
npm ci --ignore-scripts
CHROME_PATH=/opt/google/chrome/chrome npm run test:e2e
```

E2E_URL permite outra origem. A suíte cria dados fictícios e deve rodar somente na instância isolada. O teste percorre kit, scanner, resgate, cartão público, devolução, troca, caixa, relatórios e mobile. Também simula perda de resposta em venda, devolução e troca e recupera o resultado sem duplicar os registros. JavaScript da aplicação não exige Node para funcionar.

O workflow CI está configurado para H2, PostgreSQL e testes de interface. Docker e a execução hospedada no GitHub Actions não foram verificados nesta máquina; os testes locais usam Java, PostgreSQL 16 e Chrome.

## Fluxo de trabalho

Use `develop` para alterações e testes locais. Envie as mudanças para `origin/develop` e promova a versão validada para `main`. O GitHub Actions verifica as duas branches. `main` contém a versão de referência e o repositório não possui deploy público configurado.

## Base técnica e limites

Java 21, Spring Boot 4.0.9, Spring Security (sessão/CSRF/BCrypt), JDBC, PostgreSQL, Flyway, BigDecimal/NUMERIC, SSE, ZXing para QR e interface HTML/CSS/JS na mesma origem. Veja [arquitetura](docs/arquitetura.md), [API](docs/api.md), [validação](docs/validacao.md) e [próximas etapas](docs/proximas-etapas.md).

Esta versão atende a uma loja e uma instância da aplicação. Não integra emissão fiscal nem cobrança/estorno em operadoras, e não envia mensagens externas. A implantação operacional ainda exige homologação com os donos, HTTPS, backups, gestão de senhas e preparação dos dados pessoais.

### Demonstração na Vercel

Importe o repositório como um projeto Container, com `main` como branch de produção. Conecte um PostgreSQL Neon dedicado à demonstração no ambiente Production. Defina `SPRING_PROFILES_ACTIVE=prod,demo`, `PUBLIC_ORIGIN` com o domínio HTTPS e os segredos `ADMIN_PASSWORD`, `SELLER_PASSWORD` e `DEMO_MANAGER_PASSWORD`. O perfil de demonstração usa as variáveis PostgreSQL que a integração injeta. Sessões e dados persistem no banco, e a interface consulta o estoque a cada 12 segundos nesse ambiente. A branch `develop` continua disponível para testes locais.
