# Magia Olivaras

**Magia Olivaras** é uma loja acadêmica de varinhas. O repositório **LojaOlivaras** reúne a vitrine pública, a área do cliente e o painel administrativo. Os valores são em reais (BRL). Pagamento e entrega são simulados.

## Estrutura

| Pasta | Responsabilidade |
| --- | --- |
| [`frontend/`](frontend/) | Angular 21 e TypeScript. Vitrine, catálogo, carrinho, conta, pedidos, adivinhação e administração. |
| [`backend/`](backend/) | Java 21 e Spring Boot. API REST, autenticação JWT, regras de negócio e simulação dos pedidos. |
| [`backend/src/main/resources/db/migration/`](backend/src/main/resources/db/migration/) | Migrações Flyway e catálogo inicial no PostgreSQL 17. |

## Como rodar

### 1. Instale os pré-requisitos

Você precisa de Git, Docker com Docker Compose e Node.js 24 com npm. O Docker compila e executa o backend com Java 21 e sobe o PostgreSQL. A instalação local de Java, Maven e PostgreSQL é opcional.

### 2. Configure o `.env`

Clone o projeto ou abra a cópia recebida. Na primeira execução, copie o arquivo de exemplo na raiz do repositório.

```powershell
git clone https://github.com/jpdevr/LojaOlivaras.git
cd LojaOlivaras
Copy-Item .env.example .env
```

No Bash, use `cp .env.example .env`. Edite o `.env`, defina `POSTGRES_PASSWORD` e substitua `JWT_SECRET` por uma chave aleatória de pelo menos 32 bytes. Use o comando abaixo para gerar a chave no PowerShell e copie o resultado para `JWT_SECRET=`.

```powershell
[Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
```

| Variável | Exemplo local | Uso |
| --- | --- | --- |
| `POSTGRES_DB` | `olivaras` | Nome do banco. |
| `POSTGRES_USER` | `olivaras` | Usuário do banco. |
| `POSTGRES_PASSWORD` | Defina no `.env` | Senha do PostgreSQL usada pela API. |
| `POSTGRES_PORT` | `5432` | Porta do banco na máquina. Dentro do Docker, a API acessa `db:5432`. |
| `SERVER_PORT` | `8080` | Porta publicada na máquina. O contêiner continua na porta `8080`. Se mudar, atualize `API_BASE_URL` em [`frontend/src/app/core/api.ts`](frontend/src/app/core/api.ts). |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:4200` | Origem do Angular. Aceita uma lista separada por vírgulas. |
| `JWT_SECRET` | Chave aleatória de 32 bytes ou mais | Assinatura e validação dos tokens. |
| `JWT_EXPIRATION_MINUTES` | `30` | Validade do token de login. |

O Git ignora o `.env`. As variáveis de criação do PostgreSQL valem na primeira inicialização do volume. Se você reutilizar um volume existente, use as credenciais desse volume.

### 3. Suba a API e o banco

Execute estes comandos na raiz do projeto.

```powershell
docker compose up -d --build
docker compose ps
docker compose logs -f backend
```

O Flyway cria o esquema e carrega o catálogo inicial. Aguarde o backend iniciar e confira a [saúde da API](http://localhost:8080/api/v1/health) ou o [Swagger](http://localhost:8080/swagger-ui.html). No último comando, `Ctrl+C` encerra a exibição dos logs.

### 4. Suba o Angular

Em outro terminal, entre no diretório do frontend para instalar as dependências e iniciar o Angular.

```powershell
cd frontend
npm ci
npm start
```

Abra [Magia Olivaras](http://localhost:4200). Use `localhost` para corresponder à origem padrão do `.env`.

Para gerar a versão otimizada, rode `npm run build` em `frontend/`. O resultado fica em `frontend/dist/frontend/browser/`. Ao publicar como site estático, configure o servidor para encaminhar URLs da SPA, como `/admin`, para `index.html`. Ajuste a URL da API no Angular e a origem no `.env`.

Para parar o Angular, pressione `Ctrl+C` no terminal dele. Na raiz, `docker compose down` para os contêineres e preserva o banco e as imagens enviadas pelo administrador nos respectivos volumes.

### 5. Prepare o administrador no banco local

O cadastro público cria contas `CUSTOMER`. Cadastre uma conta de teste separada na loja. Depois, na raiz, substitua `admin@exemplo.com` pelo e-mail dessa conta no comando abaixo.

```powershell
$dbUser = (docker compose exec -T db printenv POSTGRES_USER).Trim()
$dbName = (docker compose exec -T db printenv POSTGRES_DB).Trim()
$promotionSql = "UPDATE app_user SET role = 'ADMIN', administrator_username = 'admin', token_version = token_version + 1, updated_at = now() WHERE lower(email) = 'admin@exemplo.com' AND active AND role = 'CUSTOMER' RETURNING email, role, administrator_username;"
$promotionSql | docker compose exec -T db psql -X -v ON_ERROR_STOP=1 -U $dbUser -d $dbName
```

Quando o resultado mostrar `ADMIN`, abra o [painel administrativo](http://localhost:4200/admin) e entre com o usuário `admin` e a senha cadastrada. O nome de usuário é único e aceita letras minúsculas, números, pontos, hífens e sublinhados. O e-mail cadastrado também funciona. A promoção invalida sessões anteriores da conta.

### Dados para demonstração

Com os contêineres ativos e as migrações aplicadas, execute na raiz do projeto.

```powershell
Get-Content -Raw -Encoding UTF8 .\backend\demo\seed.sql |
  docker compose exec -T db sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

O [seed de demonstração](backend/demo/seed.sql) popula oito clientes fictícios com endereços e pedidos no mês atual e nos 12 anteriores, com quantidades, preços do catálogo, frete e meios de pagamento variados. Inclui pedidos pendentes, em preparação, enviados e entregues, além de históricos de pedidos e de estoque. As imagens, o estoque e as contas existentes são preservados.

Entre no backoffice com seu administrador e abra **Vendas** para comparar meses e anos. Para experimentar a área do cliente, use `ana@olivaras.example.invalid` com a senha `Vitrine-demo-2026!`. Use o seed em um banco de desenvolvimento ou apresentação, pois as vendas fictícias entram nas métricas da loja. Repetir o comando preserva a primeira carga. Os exemplos mantêm as etapas em que foram carregados para demonstração. Faça um novo pedido no checkout para acompanhar o fluxo automático.

## Fluxos de uso e regras de negócio

### Vitrine e catálogo

- A página inicial e o catálogo são públicos. Visitantes podem pesquisar, abrir os detalhes de uma varinha e adicionar produtos ao carrinho.
- O catálogo inclui produtos ativos da loja, com preço, estoque e detalhes. A busca considera nome, dono de referência e descrição. A API filtra e ordena o catálogo inteiro antes de paginar. A ordenação combina nome e preço e permite configurar direção e prioridade. O modal mostra até três varinhas relacionadas por características em comum.
- Cada varinha do catálogo inicial tem três imagens WebP. As imagens iniciais e as artes da adivinhação são copiadas para `/app/catalog-images` no contêiner da API e servidas pelo backend. No PostgreSQL, `image_url` guarda o caminho da capa e `additional_image_urls` guarda os caminhos das demais imagens.
- A loja tem um tema padrão em dourado e pergaminho e quatro temas de casa. A escolha fica no navegador. O painel administrativo usa o tema padrão, sem névoa.

### Conta, endereços e favoritos

- O cadastro exige nome, e-mail único, telefone, senha e data de nascimento. A idade deve ser superior a 16 anos no fuso de São Paulo. A senha pode ter até 72 bytes em UTF-8 e o hash usa BCrypt. O login por e-mail e senha emite um JWT, que o Angular mantém em memória.
- Perfil, favoritos, adivinhação, checkout e pedidos exigem conta de cliente. Pelo perfil, o cliente edita nome e telefone e troca a senha após confirmar a atual. A troca invalida os tokens anteriores.
- O primeiro endereço vira o padrão. O cliente pode escolher outro e a remoção do padrão promove um dos endereços restantes. O botão de CEP consulta o ViaCEP diretamente pelo navegador. O formulário também aceita preenchimento manual.
- Favoritar o mesmo produto novamente mantém um único registro. Um produto esgotado pode continuar entre os favoritos, com a disponibilidade atual indicada.
- A exclusão da conta pela API exige a senha atual. Ela desativa e anonimiza a conta, as varinhas pessoais e os dados de entrega dos pedidos e remove endereços, carrinho e favoritos. O histórico de compra fica preservado no banco.

### Carrinho, checkout e pedidos

1. Adicione produtos ao carrinho. O carrinho de visitante fica no navegador. Ao entrar como cliente, a API transfere as unidades disponíveis para a conta. A transferência tem um identificador para aceitar reenvios sem duplicar itens.
2. Escolha a quantidade no modal de detalhes ou ajuste no carrinho. O botão do card adiciona uma unidade. O limite é de 99 unidades por produto, respeitando o estoque. O carrinho identifica cada produto com unidades em falta e pede confirmação antes de remover um item.
3. No checkout, informe um CPF válido, o endereço e o meio de pagamento. O servidor guarda os 11 dígitos do CPF de forma privada e apaga esse dado se a conta for excluída. O frete padrão é R$ 15,00 e fica grátis a partir de R$ 150,00 em produtos. Na confirmação, a API verifica o estoque e calcula o total novamente, grava preços, frete e endereço e retira somente os itens comprados.
4. Abra **Meus pedidos** para acompanhar a compra. O fluxo automático leva cinco minutos desde a confirmação, com uma transição por minuto para PIX, boleto e cartão.

| Tempo desde a compra | Etapa | Status na API |
| --- | --- | --- |
| Início | Pedido confirmado | `CONFIRMED` |
| 1 min | Aguardando pagamento | `AWAITING_PAYMENT` |
| 2 min | Pagamento aprovado | `PAID` |
| 3 min | Em preparação | `PROCESSING` |
| 4 min | A caminho | `SHIPPED` |
| 5 min | Entregue | `DELIVERED` |

O QR code do PIX e o boleto em PDF ficam disponíveis enquanto o pagamento está pendente. Ambos são fictícios. Após a aprovação, o administrador pode avançar manualmente o status pelo backoffice. Cada avanço fica no histórico.

### Adivinhação

- Entre como cliente e abra **Descubra sua varinha** na página inicial ou **Minha varinha** pelo menu da conta.
- Dez respostas determinam madeira, núcleo, comprimento e flexibilidade. A combinação de madeira e núcleo escolhe uma de vinte artes. A varinha pessoal custa R$ 7,00 e pode ser comprada novamente, uma unidade por pedido.
- Cada conta tem uma varinha pessoal ativa por vez. Use **Guardar e refazer teste** para arquivar a varinha, retirá-la do carrinho e liberar outro teste. A coleção permite restaurar uma varinha na ausência de outra ativa.

### Administração

- **Vendas** mostra pedidos, itens vendidos, faturamento e ticket médio por mês ou ano no fuso de São Paulo. Pedidos são contados pela criação. Faturamento e unidades consideram pagamentos aprovados. O ticket médio divide o faturamento pelo número de pedidos pagos no período. Os valores dos pedidos incluem o frete.
- **Pedidos** podem ser consultados por número, nome do cliente ou destinatário, data e status. O painel permite atualizar o andamento, consultar o histórico de status e imprimir a etiqueta de envio em PDF.
- **Estoque** mostra produtos ativos e ocultos em cards, com busca, filtros de disponibilidade e edição. O histórico registra cadastros, edições, ocultações, republicações e mudanças de saldo, inclusive baixas em compras. As movimentações ficam vinculadas ao produto. Ocultar um produto o retira da vitrine e preserva os pedidos.
- O cadastro recebe nome, preço, descrição, estoque inicial e três imagens obrigatórias, com uma capa e duas fotos adicionais. O formulário avisa sobre as imagens faltantes ao tentar cadastrar. O backend guarda uploads no volume Docker `wand_images`. Ao rodar a API diretamente, as fotos ficam em `./data/wand-images`. Use `WAND_IMAGE_DIRECTORY` para escolher outro diretório de upload e `WAND_FIXED_IMAGE_DIRECTORY` para apontar para as artes fixas, se necessário.

## Endpoints

Os caminhos são relativos a `http://localhost:8080`. Para testar rotas protegidas no [Swagger](http://localhost:8080/swagger-ui.html), execute o login e informe apenas o `accessToken` em **Authorize**. Em chamadas HTTP diretas, envie `Authorization: Bearer <accessToken>`.

- Autenticação e catálogo são públicos. Perfil, endereços, wishlist, carrinho, adivinhação e pedidos exigem o papel `CUSTOMER`. As rotas administrativas exigem `ADMIN`.
- IDs entre chaves são UUIDs. Páginas começam em zero. Catálogo e histórico retornam registros em `content`. Estoque administrativo retorna `items`, `totalPages` e `totalItems`.
- Erros comuns incluem `400` por entrada inválida, `401` por autenticação ausente ou inválida, `403` por papel insuficiente, `404` por recurso não encontrado e `409` por conflito. Erros de validação podem informar `fieldErrors`.

### Diagnóstico e documentação

| Método | Rota | Uso |
| --- | --- | --- |
| `GET` | `/api/v1/health` | Identifica a API e retorna o estado básico do serviço. |
| `GET` | `/actuator/health` | Retorna a saúde da aplicação, considerando o banco de dados. |
| `GET` | `/swagger-ui.html` | Entrada do Swagger UI. |
| `GET` | `/swagger-ui/index.html` | Interface do Swagger UI. |
| `GET` | `/v3/api-docs` | Especificação OpenAPI em JSON. |
| `GET` | `/v3/api-docs/swagger-config` | Configuração utilizada pelo Swagger UI. |
| `GET` | `/v3/api-docs.yaml` | Especificação OpenAPI em YAML, acessível com JWT válido. |

### Autenticação e catálogo

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `POST` | `/lojaolivaras/api/auth/register` | `profileName`, `email`, `password`, `phone` e `birthDate` em `AAAA-MM-DD`. Cria a conta e retorna `201`. |
| `POST` | `/lojaolivaras/api/auth/login` | `email` e `password`. Retorna `accessToken`, `tokenType`, `expiresIn` em segundos e `user`. |
| `POST` | `/lojaolivaras/api/auth/admin/login` | `username` e `password`. Autentica contas administrativas. |
| `GET` | `/lojaolivaras/api/catalogo/list-item` | Compras e consultas públicas usam o catálogo de varinhas ativas. `page=0`, `size=20` por padrão. `size` aceita de 1 a 100. |
| `GET` | `/lojaolivaras/api/catalogo/search` | Busca por `q` e filtros `wood`, `core`, `flexibility`, `maker`, `canonTier`, `minPrice`, `maxPrice`, `onlyAvailable` e `exactAttributes`. Ordem por `sortBy=name\|price`, `nameDirection` e `priceDirection` (`ASC` ou `DESC`). |
| `GET` | `/lojaolivaras/api/catalogo/filters` | Opções de madeira, núcleo, flexibilidade e fabricante. |
| `GET` | `/lojaolivaras/api/catalogo/item-detail/{id}` | Detalhes e estoque de uma varinha pública. `imageUrls` lista as imagens na ordem de exibição. |
| `GET` | `/lojaolivaras/api/catalogo/item-detail/{id}/related` | Até três varinhas relacionadas do catálogo. |
| `GET` | `/lojaolivaras/api/catalogo/imagens/{id}.{extension}` | Exibe um arquivo local cadastrado pelo administrador. A extensão é `jpg` ou `png`. |
| `GET` | `/lojaolivaras/api/catalogo/imagens/fixas/catalogo/{slug}/{number}.webp` | Foto do catálogo inicial. `number` vai de `01` a `03`. |
| `GET` | `/lojaolivaras/api/catalogo/imagens/fixas/personalizadas/{name}.webp` | Arte de adivinhação identificada por `varinha-NN`. |

### Perfil e endereços

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `GET` | `/lojaolivaras/api/profile` | Dados da própria conta. |
| `POST` | `/lojaolivaras/api/profile/edit` | Atualiza `profileName`, `phone` ou ambos. |
| `POST` | `/lojaolivaras/api/profile/change-password` | `currentPassword` e `newPassword`. Retorna `204`. |
| `POST` | `/lojaolivaras/api/profile/deleteaccount` | `currentPassword`. Desativa e anonimiza a conta. Retorna `204`. Disponível por API. |
| `GET` | `/lojaolivaras/api/profile/address` | Lista os endereços próprios. |
| `POST` | `/lojaolivaras/api/profile/address/add` | Cria endereço e retorna `201`. |
| `POST` | `/lojaolivaras/api/profile/address/edit/{addressId}` | Substitui os dados de um endereço próprio. |
| `POST` | `/lojaolivaras/api/profile/address/delete/{addressId}` | Remove endereço e retorna `204`. |
| `POST` | `/lojaolivaras/api/profile/address/default/{addressId}` | Define o endereço como padrão da conta. |

Para criar ou editar endereço, envie `recipient`, `zipCode`, `street`, `number`, `district`, `city` e `state`. O corpo também aceita `label`, `complement`, `reference` e `defaultAddress`. O CEP aceita oito dígitos com hífen opcional e o estado recebe a sigla de duas letras.

### Wishlist e adivinhação

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `GET` | `/lojaolivaras/api/wishlist/list` | Lista os favoritos da conta. |
| `POST` | `/lojaolivaras/api/wishlist/add` | `itemId` do catálogo. Salva um favorito. |
| `POST` | `/lojaolivaras/api/wishlist/remove` | `itemId` do catálogo. Remove o favorito. |
| `POST` | `/lojaolivaras/api/wishlist/clear` | Limpa todos os favoritos. Disponível por API. |
| `GET` | `/lojaolivaras/api/profile/wand-divination/questions` | Dez perguntas com quatro alternativas por pergunta. |
| `GET` | `/lojaolivaras/api/profile/wand-divination` | Varinha pessoal atual ou `204` se ainda não houver uma. |
| `POST` | `/lojaolivaras/api/profile/wand-divination` | `answers`, lista de dez índices de `0` a `3` na ordem das perguntas. Retorna a varinha pessoal. |
| `GET` | `/lojaolivaras/api/profile/wand-divination/archive` | Lista as varinhas pessoais guardadas. |
| `POST` | `/lojaolivaras/api/profile/wand-divination/{wandId}/restore` | Recupera uma varinha guardada quando a conta não tem outra ativa. |
| `DELETE` | `/lojaolivaras/api/profile/wand-divination/{wandId}` | Retira a varinha ativa e guarda na coleção. Retorna `204`. |

### Carrinho

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `GET` | `/lojaolivaras/api/cart/list` | Itens, disponibilidade e totais da conta. |
| `GET` | `/lojaolivaras/api/cart/item-detail/{itemId}` | Detalhes de um produto do próprio carrinho, inclusive varinhas pessoais. |
| `GET` | `/lojaolivaras/api/cart/total` | `totalGalleons` e `totalItems`. O Angular usa o total de unidades na navegação. |
| `POST` | `/lojaolivaras/api/cart/add` | `itemId` e `quantity`. Adiciona ou soma unidades. |
| `POST` | `/lojaolivaras/api/cart/merge` | `transferId` e `items`, lista com pares `itemId` e `quantity`. Retorna `skippedUnits` e `skippedItems`. |
| `POST` | `/lojaolivaras/api/cart/update-quantity/{itemId}` | `quantity`. Substitui a quantidade de um produto no carrinho. |
| `POST` | `/lojaolivaras/api/cart/remove` | `itemId`. Retira o produto do carrinho. |
| `POST` | `/lojaolivaras/api/cart/clear` | Esvazia o carrinho. |

### Checkout e pedidos

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `GET` | `/lojaolivaras/api/checkout/addresses` | Lista endereços próprios para entrega usando a consulta do perfil. |
| `GET` | `/lojaolivaras/api/checkout/shipping` | Regra de frete em reais com `standard` e `freeFrom`. |
| `POST` | `/lojaolivaras/api/checkout/confirm` | `addressId`, `paymentMethod`, `cpf` com ou sem pontuação e `itemIds` opcional para seleção parcial. Sem `itemIds`, tenta comprar o carrinho inteiro. Cria o pedido e retorna `201`. |
| `GET` | `/lojaolivaras/api/checkout/order/{id}` | Detalhes de pedido próprio, incluindo itens e endereço. |
| `GET` | `/lojaolivaras/api/checkout/payment-status/{orderId}` | Etapa atual do pedido e situação do pagamento. Inclui QR code em data URI para PIX pendente. |
| `GET` | `/lojaolivaras/api/checkout/order/{id}/boleto` | PDF de um pedido que usa boleto. |
| `GET` | `/lojaolivaras/api/profile/orders` | Histórico em ordem decrescente de criação. `page=0` e `size=20` por padrão, com `size` de 1 a 50. |
| `GET` | `/lojaolivaras/api/profile/orders/` | Alias do histórico com barra final. |

### Administração

| Método | Rota | Entrada e resultado |
| --- | --- | --- |
| `GET` | `/lojaolivaras/api/admin/sales` | Métricas com `period=MONTH` ou `YEAR`, `year` e `month`. Para clientes antigos, aceita `days` de 1 a 90. |
| `GET` | `/lojaolivaras/api/admin/orders` | Pedidos paginados com `q`, `date` (AAAA-MM-DD), `status`, `page` e `sort` (`RECENT`, `OLDEST`, `TOTAL_HIGH`, `TOTAL_LOW`). |
| `GET` | `/lojaolivaras/api/admin/orders/{id}` | Detalhes, itens, endereço e histórico do pedido. |
| `PATCH` | `/lojaolivaras/api/admin/orders/{id}/status` | Aplica uma transição permitida de `status` e registra o evento. |
| `GET` | `/lojaolivaras/api/admin/orders/{id}/shipping-label` | Etiqueta de envio em PDF. |
| `GET` | `/lojaolivaras/api/admin/inventory` | Estoque paginado. Aceita `search`, `page`, `availability` (`ALL`, `AVAILABLE`, `LOW`, `OUT`, `HIDDEN`) e `sort` (`NAME`, `PRICE`, `STOCK`). |
| `POST` | `/lojaolivaras/api/admin/inventory` | Cadastra uma varinha por `multipart/form-data`, com três imagens obrigatórias. Retorna `201`. |
| `PUT` | `/lojaolivaras/api/admin/inventory/{id}` | Edita a mesma varinha por `multipart/form-data`. O envio de imagens substitui a galeria inteira. |
| `PATCH` | `/lojaolivaras/api/admin/inventory/{id}/stock` | `change`, inteiro positivo para entrada ou negativo para retirada. Retorna o saldo atualizado. |
| `PATCH` | `/lojaolivaras/api/admin/inventory/{id}/visibility` | `active` define se a varinha aparece na loja. |
| `GET` | `/lojaolivaras/api/admin/inventory/history` | Até 100 movimentações recentes de produtos. |
| `GET` | `/lojaolivaras/api/admin/inventory/{id}/history` | Até 100 movimentações recentes do produto. |

Os campos monetários com sufixo `Galleons` mantêm o nome histórico por compatibilidade da API. Todos representam valores em BRL, com a mesma quantidade numérica registrada antes da atualização.

A parte `product` deve ter tipo `application/json` e incluir `name`, `description`, `priceGalleons` e `stock`. Os campos opcionais são `wood`, `core`, `lengthInches`, `flexibility` e `maker`. No cadastro, envie os três arquivos na parte `images` e coloque a capa primeiro. Em uma edição, omita `images` para manter a galeria ou envie de um a três arquivos para substituí-la. Cada arquivo deve ser PNG ou JPEG, com até 5 MB e 4096 × 4096 pixels.

```powershell
curl.exe "http://localhost:8080/lojaolivaras/api/admin/inventory" `
  -H "Authorization: Bearer $adminToken" `
  -F "product=@produto.json;type=application/json" `
  -F "images=@capa.png" `
  -F "images=@detalhe.jpg" `
  -F "images=@outro-angulo.jpg"
```

## Roteiro de validação manual no Postman

Use uma instância local de demonstração. O roteiro cria contas, endereços, produtos e pedidos e movimenta o estoque. Os valores dos exemplos são fictícios.

### Preparar o ambiente

1. Crie um ambiente no Postman com a variável `apiBase` igual a `http://localhost:8080/lojaolivaras/api`. Nos exemplos, use a URL completa, como `{{apiBase}}/auth/register`. Em requisições `GET`, deixe **Body → none**.
2. Em **Body → raw → JSON**, cole os corpos JSON indicados. Use **Params** para filtros de busca. Em rotas públicas, selecione **Authorization → No Auth**. Para rotas protegidas, selecione **Bearer Token** e informe `{{tokenA}}`, `{{tokenB}}` ou `{{tokenAdmin}}`, sem digitar o prefixo `Bearer`. [Autorização no Postman](https://learning.postman.com/docs/use/send-requests/authorization/authorization/) · [Corpo e parâmetros](https://learning.postman.com/docs/use/send-requests/create-requests/parameters/)
3. Copie manualmente cada `accessToken` ou `id` da resposta para a variável indicada. Mantenha tokens e senhas somente nos valores locais do seu ambiente. Nos testes entre contas, confira qual token está selecionado antes de enviar.

### 1. Cadastro, login e dados faltantes

Envie `POST /auth/register` sem token. Guarde o `id` retornado como `userIdA`.

```json
{
  "profileName": "Ana Postman",
  "email": "ana@postman.example.invalid",
  "password": "Postman-local-2026!",
  "phone": "11987654321",
  "birthDate": "1998-01-10"
}
```

- Crie B com `profileName` igual a `Bruno Postman` e `email` igual a `bruno@postman.example.invalid`. As duas criações válidas devem retornar `201` e `role: CUSTOMER`. Se os e-mails já existirem, use dois inéditos e ajuste os logins.
- Reenvie o cadastro com o e-mail de A. Espere `409`. Com outro e-mail, retire `birthDate`, envie `birthDate: "texto"` ou informe uma data correspondente a uma pessoa de 10 anos. Espere `400` em cada caso. Para conferir o limite, tente a data em que a pessoa completa 16 anos hoje e espere `400`. A data de nascimento deve ser anterior à data de 16 anos atrás no fuso de São Paulo.
- Repita com nome vazio, e-mail inválido, telefone com letras e senha ausente, uma alteração por requisição. Espere `400`. Quando o formato da resposta tiver `fieldErrors`, confira o campo apontado.

Envie `POST /auth/login` sem token, primeiro para A e depois para B, trocando o e-mail. Copie os tokens para `tokenA` e `tokenB`. Espere `200`. Reenvie com senha incorreta e espere `401`.

```json
{
  "email": "ana@postman.example.invalid",
  "password": "Postman-local-2026!"
}
```

Use um administrador já configurado conforme a seção [Prepare o administrador no banco local](#5-prepare-o-administrador-no-banco-local). Envie `POST /auth/admin/login` sem token com o usuário e a senha desse admin e salve o `accessToken` como `tokenAdmin`. Espere `200` e `user.role: ADMIN`. Repita com o e-mail e a senha de A. Espere `401`.

```json
{
  "username": "{{adminUsername}}",
  "password": "{{adminPassword}}"
}
```

### 2. Endereços e dados de outro cliente

Envie `POST /profile/address/add` com `tokenA`. Espere `201` e salve o `id` como `addressA`. Repita com `tokenB` e um destinatário diferente para preparar o endereço B.

```json
{
  "label": "Casa de teste",
  "recipient": "Ana Postman",
  "zipCode": "01310-100",
  "street": "Rua de Teste",
  "number": "100",
  "district": "Centro",
  "city": "São Paulo",
  "state": "SP",
  "defaultAddress": true
}
```

1. Com `tokenA`, repita trocando `zipCode` por `"12A"`, `state` por `"SPX"` e omitindo `street`, separadamente. Espere `400`. Com `"number": "s/n"` e os demais campos válidos, espere `201`. Se a validação da entrega exigir existência de CEP e UF, experimente `"zipCode": "99999-999"` e `"state": "ZZ"`. Registre se a validação é apenas de formato ou também geográfica.
2. Envie `GET /profile` como A e B e compare os IDs. Depois envie `GET /profile?userId={{userIdA}}` com `tokenB`. A resposta deve continuar vinculada a B. Use `GET /profile/address` para verificar que B só recebe seus próprios endereços.
3. Com `tokenB`, envie `POST /profile/address/edit/{{addressA}}` com o JSON acima. Espere `404`, sem os dados de A na resposta. No checkout da etapa 4, B também tentará usar `addressA`.

### 3. Cadastro de produto, fotos e publicação no catálogo

Envie `POST /admin/inventory` com `tokenAdmin`. Em **Body → form-data**, use estas linhas. Para `product`, selecione **Text** e defina o **Content-Type da parte** como `application/json`. Se preferir, salve o JSON em um arquivo local e envie-o como **File** com o mesmo tipo de conteúdo. Deixe o Postman definir o `Content-Type` global de `multipart/form-data` com o boundary. [Como enviar form-data no Postman](https://learning.postman.com/docs/use/send-requests/create-requests/parameters/#form-data)

| Chave | Tipo | Valor |
| --- | --- | --- |
| `product` | Text | JSON abaixo |
| `images` | File | Imagem de capa em PNG ou JPEG |
| `images` | File | Segunda imagem em PNG ou JPEG |
| `images` | File | Terceira imagem em PNG ou JPEG |

```json
{
  "name": "Varinha Postman d'Oliva",
  "description": "Produto fictício para validar estoque e checkout.",
  "priceGalleons": 65.50,
  "stock": 1,
  "wood": "Carvalho",
  "core": "Pena de fênix",
  "lengthInches": 12.5,
  "flexibility": "Média",
  "maker": "Ateliê de teste"
}
```

- Antes da criação válida, envie versões com `"stock": "abc"`, `"stock": 1.5`, `"priceGalleons": "abc"`, preço ausente e apenas duas imagens, sempre isolando a alteração. Espere `400`. Experimente também um arquivo de texto no lugar de uma foto. Espere `400`. Confira em `GET /admin/inventory?search=Varinha%20Postman` que as tentativas rejeitadas não criaram produtos. Para avaliar se o tipo JSON é estrito, faça um envio separado com outro nome e troque o preço por `"65.50"` entre aspas. Registre se a API rejeita o texto ou o converte.
- Com os dados válidos e três arquivos, espere `201` e guarde `id` como `itemId`. Confirme estoque `1` e três caminhos em `imageUrls`. Envie `GET /catalogo/item-detail/{{itemId}}` sem token. Espere `200` com o mesmo preço, estoque e galeria. Abra cada URL retornada com `GET` no mesmo host, usando o caminho completo da imagem. Espere `200` e `Content-Type` de imagem.
- Para editar, envie `PUT /admin/inventory/{{itemId}}` com o mesmo formulário, alterando só a descrição em `product` e omitindo `images`. Espere `200`, o mesmo ID e a galeria original. Confirme a nova descrição no detalhe público.
- Em `GET /catalogo/search` com `tokenA`, use `q` igual a `d'Oliva` em **Params**. Em `GET /admin/inventory` com `tokenAdmin`, use `search` com o mesmo valor. As duas buscas devem responder normalmente e encontrar o nome literal. Em `GET /admin/orders`, use `sort` igual a `QUALQUER` e espere `400`. A busca por apóstrofo e a rejeição da ordenação fora das opções verificam o comportamento das entradas. A conferência de proteção SQL também depende de revisar o uso de parâmetros vinculados nas consultas.
- Com `tokenAdmin`, envie `PATCH /admin/inventory/{{itemId}}/visibility` com `{"active": false}`. Espere `200` e depois `404` em `GET /catalogo/item-detail/{{itemId}}`. Envie `{"active": true}` na mesma rota de visibilidade e confirme `200` no detalhe público. Essa verificação é da presença na vitrine. Use a etapa anterior para conferir a leitura pública das fotos.

### 4. Compra condicionada ao estoque e acesso a pedidos

Com `tokenA`, envie `POST /cart/add`. Use a varinha de estoque `1` cadastrada acima.

```json
{"itemId": "{{itemId}}", "quantity": 1}
```

1. Faça as tentativas inválidas antes de adicionar a unidade válida. Envie `quantity` como `"abc"`, `0` e `1.5`, em requisições separadas. O resultado esperado para quantidade que não é um inteiro positivo é `400`. Se alguma passar, consulte `GET /cart/list` para ver o valor gravado. Esvazie o carrinho descartável com `POST /cart/clear` antes de continuar. Com `quantity: 2` e estoque `1` espere `409`. Com `quantity: 1` espere `200`.
2. Com `tokenAdmin`, envie `PATCH /admin/inventory/{{itemId}}/stock` com `{"change": -1}`. Confira saldo `0`. Uma segunda retirada idêntica deve retornar `409`. Com A, confirme que `GET /cart/list` indica o item como indisponível.
3. Com `tokenA`, envie `POST /checkout/confirm` com o corpo abaixo. Sem estoque, espere `409` e confira que não foi criado um pedido. Reponha uma unidade com `PATCH /admin/inventory/{{itemId}}/stock` e corpo `{"change": 1}` usando o admin. Confira o novo saldo no detalhe público.
4. No mesmo checkout, omita `cpf` e depois use `"cpf": "11111111111"`. Espere `400`. Volte ao CPF de teste abaixo, espere `201` e salve o `id` como `orderIdA`. Confirme que o produto saiu do carrinho, o estoque voltou para `0` e o total inclui o frete informado pela API.

```json
{
  "addressId": "{{addressA}}",
  "paymentMethod": "PIX",
  "cpf": "52998224725",
  "itemIds": ["{{itemId}}"]
}
```

5. Com `tokenB`, adicione ao carrinho outra varinha disponível obtida em `GET /catalogo/list-item`. Envie o mesmo JSON de checkout, substituindo `itemIds` pelo ID dessa varinha, mas mantendo `addressA`. Espere `404`.
6. Com `tokenA`, envie `GET /checkout/order/{{orderIdA}}` e `GET /checkout/payment-status/{{orderIdA}}`. Espere `200`. Repita ambas com `tokenB` e espere `404`. A rota `GET /checkout/order/{{orderIdA}}/boleto` também deve retornar `404` para B antes de verificar o meio de pagamento. Em `GET /profile/orders`, confirme que o pedido aparece para A e fica fora da lista de B. As chamadas `GET` usam corpo vazio.

### 5. Permissões e exposição de dados

| Requisição | Sessão | Resultado esperado |
| --- | --- | --- |
| `GET /admin/sales?period=MONTH` | Sem token ou com token inválido | `401` |
| `GET /admin/orders`, `GET /admin/orders/{{orderIdA}}`, `GET /admin/inventory` e `GET /admin/inventory/history` | `tokenA` | `403` em cada rota |
| `POST /admin/inventory` com o formulário da etapa 3 | `tokenA` | `403` e nenhum produto novo |
| `POST /cart/add` com o corpo da etapa 4 | `tokenAdmin` | `403` |
| `POST /checkout/confirm` com o corpo da etapa 4 | `tokenAdmin` | `403` e nenhum pedido novo |
| `GET /admin/sales?period=MONTH`, `GET /admin/orders` e `GET /admin/inventory` | `tokenAdmin` | `200` em cada rota |

Compare **Body** e **Headers** das respostas válidas e inválidas. Senha, hash de senha e segredos do servidor devem ficar fora das respostas. O token aparece no login. A senha vai no corpo do login e o CPF vai no corpo do checkout, portanto deixe esses valores fora da URL e das capturas da apresentação. Confira se o CPF, com ou sem pontuação, fica fora das respostas de pedido, pagamento, histórico e confirmação, inclusive no admin.

Em `GET /admin/orders`, confira que o admin recebe apenas dados de resumo, como número, nome do cliente ou destinatário, data e situação. Em `GET /admin/orders/{{orderIdA}}`, confirme que o endereço de envio aparece para o admin. Em `GET /catalogo/item-detail/{{itemId}}` sem token, procure somente dados do produto. Em respostas de erro, confira se o corpo fica restrito à mensagem de erro e aos campos de validação, sem dados de outra conta, instruções SQL ou rastros de execução.

### 6. Históricos, etiqueta e validação de endereço

- Com `tokenAdmin`, envie `GET /admin/inventory/{{itemId}}/history` e `GET /admin/inventory/history`. Compare `event`, `productId`, `stockBefore`, `stockAfter` e data com os passos de cadastro, ajuste e compra. Procure `CREATED`, `ADJUSTMENT` e `STOCK`. Confirme que uma retirada rejeitada não registrou movimento.
- Com o admin, acompanhe `GET /admin/orders/{{orderIdA}}` durante os cinco minutos após a compra. Confira mudanças em `history`, com estado anterior, novo estado, origem e horário. Para testar mudança manual com calma, use um pedido aprovado do seed e escolha um status presente em `allowedStatuses`. Envie `PATCH /admin/orders/{{id}}/status` com `{"status": "SHIPPED"}` quando `SHIPPED` estiver entre as opções. Espere `200` e um evento `ADMIN`. Repetir o mesmo status não deve duplicar o evento. Uma transição incompatível deve retornar `409`.
- Com `tokenAdmin`, envie `GET /admin/orders/{{orderIdA}}/shipping-label`. Espere `200`, `Content-Type: application/pdf`, `Cache-Control: no-store` e um arquivo `etiqueta-<id>.pdf`. Salve pelo menu da resposta e confira número do pedido, destinatário, rua, número, bairro, cidade, UF e CEP. Compare com `address` no detalhe administrativo. Confira que CPF e credenciais estão ausentes. Repita sem token e com `tokenA`. Espere `401` e `403`, respectivamente. Use um UUID válido inexistente e espere `404`. [Como salvar uma resposta](https://learning.postman.com/docs/use/send-requests/response-data/responses/#saving-responses)
- Por último, se estiver usando a conta descartável A, envie `POST /profile/deleteaccount` com `tokenA` e corpo `{"currentPassword": "Postman-local-2026!"}`. Espere `204`. Com o admin, confira `shippingAvailable: false` no pedido e `409` ao solicitar a etiqueta. O token antigo de A deve receber `401` em `GET /profile`.

### 7. Desempenho da API

Com o mesmo banco e os mesmos filtros, envie cada requisição abaixo uma vez após iniciar a API. Anote esse tempo. Depois repita cinco vezes, uma chamada por vez. Registre código HTTP, tempo mediano e maior tempo em **Response time**, além do tamanho da resposta. Use o mesmo ambiente ao comparar resultados. [Tempo e tamanho da resposta no Postman](https://learning.postman.com/docs/use/send-requests/response-data/responses/#response-time)

| Requisição | Sessão |
| --- | --- |
| `GET /catalogo/list-item?page=0&size=20` | Sem token |
| `GET /catalogo/search?q=Ron&page=0&size=20` | Sem token |
| `GET /profile/orders?page=0&size=20` | Cliente ativo |
| `GET /admin/sales?period=MONTH` e `GET /admin/sales?period=YEAR` | Admin |
| `GET /admin/orders?page=0` e `GET /admin/inventory?page=0` | Admin |

Os tempos do Postman são da API. Se a navegação continuar lenta com a API respondendo rápido, registre separadamente o carregamento e a renderização no navegador.

## Licença

O código usa a [licença MIT](LICENSE). As licenças das fontes ficam em [`frontend/public/assets/fonts/`](frontend/public/assets/fonts/).
