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

Em `CORS_ALLOWED_ORIGINS`, liste apenas origens confiáveis do frontend, separadas por vírgulas, com protocolo e porta quando necessário. Use o mesmo hostname para frontend e API no desenvolvimento. Em produção, use HTTPS e frontend no mesmo site da API (`SameSite=Strict`).

Antes do primeiro POST, obtenha o token CSRF com uma requisição GET. O navegador mantém os cookies HttpOnly. Envie o valor recebido no JSON em todo POST, PUT, PATCH e DELETE, inclusive no cadastro, login, refresh e logout.

```js
const api = "http://localhost:8080/api/v1"
const options = { credentials: "include" }
const response = await fetch(api + "/auth/csrf", options)
if (!response.ok) throw new Error("Falha ao obter CSRF")
const { headerName, token } = await response.json()

async function login(email, password) {
  return fetch(api + "/auth/login", {
    ...options,
    method: "POST",
    headers: { "Content-Type": "application/json", [headerName]: token },
    body: JSON.stringify({ email, password })
  })
}
```

- Envie `credentials: "include"` também nas leituras. Se o cookie CSRF se perder, obtenha um novo token.
- Após 401 por expiração do acesso (15 minutos), faça uma única chamada a `POST /api/v1/auth/refresh` e repita a requisição original uma vez. O refresh dura 7 dias e é substituído a cada uso. Em caso de 401 na renovação, solicite novo login.
- `POST /api/v1/auth/logout` encerra a sessão atual. `POST /api/v1/auth/logout-all` exige acesso válido e encerra todas. Trocar a senha também encerra todas as sessões.
- A migração V7 invalida sessões antigas. Antes de atualizar um banco existente sem histórico Flyway, faça backup e confira o esquema e a versão de referência. A aplicação não assume automaticamente uma versão para bancos já preenchidos.

### 📚 Documentação da API (Swagger)
Somente com o perfil `dev`, a documentação interativa e viva da API estará disponível através do Swagger UI.

👉 Acesse no navegador: http://localhost:8080/swagger-ui.html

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
