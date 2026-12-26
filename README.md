# 🚀 To-Do List API - Java 21 & Spring Boot 4

Uma API RESTful robusta e conteinerizada para gerenciamento de tarefas (To-Do List). Desenvolvida com as melhores práticas de Engenharia de Software, utilizando **Java 21 LTS**, **Spring Boot 4**, **PostgreSQL** e testes automatizados com **Testcontainers**.

---

## 🛠️ Tecnologias Utilizadas

O ecossistema do projeto foi construído focando em performance, segurança e facilidade de manutenção:

* **Linguagem:** Java 21 LTS (Records, Pattern Matching, UUID nativo)
* **Framework:** Spring Boot 4 (Spring Web, Spring Data JPA, Validation)
* **Banco de Dados:** PostgreSQL 16
* **Testes:** JUnit 5, Mockito e Testcontainers
* **Documentação:** Springdoc OpenAPI (Swagger 3)
* **DevOps / Infraestrutura:** Docker, Docker Compose (Multi-stage Build)
* **Gerenciador de Dependências:** Maven

---

## 🏗️ Arquitetura e Padrões Aplicados

O projeto adota uma arquitetura em camadas focada na separação de responsabilidades e regras de negócio blindadas:

* **Domain Model:** Entidades JPA ricas e Enums fortemente tipados.
* **DTOs com Java Records:** Estruturas de dados imutáveis para tráfego entre a API e a camada de serviço.
* **Service Layer:** Centralização das regras de negócio com controle transacional (`@Transactional`).
* **Global Exception Handling:** Captura e tratamento padronizado de exceções (RFC 7807) via `@RestControllerAdvice`, garantindo respostas limpas (ex: 400 Bad Request para validações nulas, 404 Not Found para UUIDs inexistentes).

---

## ⚙️ Pré-requisitos

Como a aplicação é 100% conteinerizada, as dependências locais são mínimas. Você só precisa ter instalado no seu ambiente (seja no Ubuntu, Linux Mint, macOS ou Windows):

* **Docker** e **Docker Compose**
* *(Opcional)* JDK 21 instalado localmente caso deseje rodar a aplicação via Maven sem o Docker.

---

## 🚀 Como Executar a Aplicação

### Opção 1: Via Docker Compose (Recomendado)
A maneira mais fácil e rápida de rodar. Um único comando subirá o banco de dados e a aplicação em containers isolados.

1. Copie `.env.example` para `.env` e configure as credenciais e uma chave `JWT_SECRET` aleatória de pelo menos 32 bytes.
2. Na raiz do projeto, execute o comando de orquestração:
   ```bash
   docker compose up --build -d
   ```

### Opção 2: Via Maven Local (Para Desenvolvimento)
Caso queira rodar o Spring Boot localmente enquanto mantém apenas o banco de dados no Docker.

Suba apenas a infraestrutura do banco de dados:
```bash
  docker compose up postgres-db -d
```

Exporte as variáveis do arquivo `.env` no terminal ou configure-as na IDE. Dê permissão de execução ao wrapper do Maven e inicie a aplicação:

```bash
    chmod +x mvnw
    ./mvnw spring-boot:run
```


### Autenticação no navegador

O login abre uma sessão de até **168 horas** no PostgreSQL. A API entrega um access JWT de até 15 minutos em JSON e um refresh opaco em cookie HttpOnly. O cliente guarda o access apenas em memória e envia `Authorization: Bearer <accessToken>`. Cada renovação troca os dois tokens e preserva o prazo do login. Ao recarregar a página, a primeira chamada protegida restaura o acesso usando o cookie.

| Operação | Entrada | Sucesso |
| --- | --- | --- |
| `GET /api/v1/auth/csrf` | Credenciais de cookie habilitadas | 200 com `headerName` e `token` |
| `POST /api/v1/auth/login` | JSON com `email` e `password`, CSRF | 200 com `accessToken`, `tokenType`, `sessionId` e cookie de refresh |
| `POST /api/v1/auth/refresh` | Cookie de refresh e CSRF | 200 com novo acesso e novo cookie |
| `POST /api/v1/auth/logout` | Cookie de refresh ou Bearer, com CSRF | 204, inclusive se a sessão já terminou |
| `POST /api/v1/auth/logout-all` | Bearer válido e CSRF | 204 e encerramento das sessões da conta |

Compartilhe uma instância do módulo entre os componentes da aplicação. O módulo usa Fetch e também funciona em React.

```javascript
import { createApiClient } from "./frontend/api-client.mjs"

const api = createApiClient("http://localhost:8080/api/v1")
await api.login(email, password)

const [profile, tasks] = await Promise.all([
  api.request("users/profile").then(response => response.json()),
  api.request("tasks").then(response => response.json())
])
await api.logout()
```

O cliente obtém o CSRF e inclui o cabeçalho em operações de escrita. Requisições simultâneas aguardam uma única renovação por aba. Um 401 de acesso permite uma repetição com o novo Bearer. Um 401 na renovação exige login. Um 403 chega ao chamador. Para escritas, use corpos reutilizáveis como strings JSON, Blob ou FormData. Web Locks serializa as operações de sessão entre abas da mesma origem quando disponível. Sem Web Locks, a fila cobre uma aba. Dois usos efetivos do mesmo refresh encerram a sessão. Uma resposta de refresh perdida também pode exigir novo login.

O relatório inclui as decisões de transporte, o plano de migração, os arquivos completos e o checklist de produção. [Auditoria de autenticação](docs/autenticacao.md)

### 📚 Documentação da API (Swagger)
Somente com o perfil `dev`, a documentação interativa e viva da API estará disponível através do Swagger UI.

👉 Acesse no navegador: http://localhost:8080/swagger-ui.html

### Foto de perfil

Use `/api/v1/users/profile/photo` com o Bearer da conta autenticada. O campo `photoUrl` de `GET /api/v1/users/profile` aponta para essa rota quando há foto e vale `null` quando não há. A URL é privada e sempre representa a conta da sessão atual.

| Método | Operação | Sucesso | Caso especial |
| --- | --- | --- | --- |
| POST | Cadastrar | 201 | 409 se já existir |
| GET | Baixar imagem | 200 | 404 sem foto |
| PUT | Substituir | 204 | 404 sem foto |
| DELETE | Remover | 204 | 404 sem foto |

Em POST e PUT, envie `multipart/form-data` com o campo `file`. São aceitos JPEG e PNG de até 15 MiB, com até 12000 pixels por lado e 50 megapixels. O servidor aplica a rotação da câmera, reduz a imagem para no máximo 1024 pixels por lado e a regrava sem os metadados originais, como a localização GPS. Arquivos recusados retornam `application/problem+json` com o motivo em `detail`. Envie o cabeçalho CSRF nas operações de escrita.

```javascript
const form = new FormData()
form.append("file", input.files[0])
const response = await api.request("users/profile/photo", {
  method: profile.photoUrl ? "PUT" : "POST",
  body: form
})
```

### Datas e horários

Envie `dueDate` em ISO 8601 com fuso explícito. Por exemplo, `2099-01-10T23:30:00-03:00` retorna como `2099-01-11T02:30:00Z`. A API responde em UTC e pode incluir frações de segundo. O PostgreSQL armazena os instantes em `TIMESTAMPTZ`.

Antes de aplicar a migração V8 em um banco existente, configure `LEGACY_TIME_ZONE` com o fuso da JVM que gravou os dados antigos. O padrão local é `America/Recife` e o Docker Compose usa `UTC`. Um valor incorreto desloca os horários antigos. Se várias aplicações gravaram em fusos diferentes, revise os registros antes de migrar.

### 🧪 Como Executar os Testes
O projeto conta com cobertura de testes unitários (Mockito) para a camada de regras de negócio e testes de integração utilizando Testcontainers.

Durante os testes de integração, o Testcontainers sobe um container efêmero do PostgreSQL em background, executa as requisições HTTP reais contra o banco e destrói o container automaticamente ao finalizar.

Para rodar a bateria completa de testes:
```bash
    ./mvnw clean test
```
### 👨‍💻 Autor
Wdenberg Ramos

Full Stack Developer
