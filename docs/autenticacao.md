# Autenticação da Task API

## 1. Auditoria anterior à refatoração

O diagnóstico considera a árvore de trabalho após a tarefa interrompida. O login autenticava e-mail e senha via `AuthenticationManager`, `AuthorizationService` e BCrypt. Gravava dois JWTs em cookies HttpOnly. O filtro validava o JWT de acesso e consultava a sessão e o usuário em cada requisição. A janela de acesso era de 15 minutos, com teto absoluto de sete dias para a sessão.

A renovação verificava o JWT de refresh, bloqueava a linha por identificador assinado e comparava o hash com o valor corrente. Um token anterior válido da mesma família revogava a sessão. O logout revogava uma sessão e limpava os cookies. Logout global e troca de senha removiam as sessões da conta. O cliente agrupava os 401 durante a renovação e propagava 403.

| Achado | Severidade | Arquivo/ponto | Impacto |
| --- | --- | --- | --- |
| A chave HS256 só precisava ser não vazia e havia uma chave de exemplo copiável | Alta se usada em produção | TokenService, .env.example | Aceitação de configurações com segredo curto ou conhecido |
| A criação da sessão podia ocorrer depois de uma troca concorrente de senha validada anteriormente | Alta | AuthController, UserController | Uma sessão baseada na senha anterior podia sobreviver à revogação global |
| Os dois tokens eram JWTs em cookies. O vínculo de reuso dependia da assinatura do refresh | Mudança de contrato | CookieService, RefreshTokenService, SecurityFilter | A migração para Bearer em memória e refresh aleatório exige atualizar cliente e persistência juntos |
| O refresh inválido retornava 401 vazio, o filtro gerava JSON próprio e o serviço podia devolver um usuário nulo | Média | AuthController, JwtAuthenticationEntryPoint, AuthorizationService | Tratamento inconsistente de login recusado, expiração e acesso negado |
| IP de origem confiava em cabeçalhos enviados pelo cliente e os metadados não tinham limites antes da gravação | Média | AuthController | Informações de dispositivo incorretas ou falhas por tamanho de coluna |
| Cada autorização válida lê a sessão e o usuário | Custo operacional | SecurityFilter, RefreshTokenRepository | Uma consulta adicional por requisição autenticada permite revogação na próxima autorização |

BCrypt, CORS com origens explícitas, CSRF, Flyway, gestão de dispositivos e bloqueio transacional foram reaproveitados. A autenticação de credenciais saiu do controller. A emissão de JWT de refresh, a autenticação por cookie de acesso e os DTOs antigos de transporte foram removidos.

## 2. Plano de refatoração e migração

1. Preservar o histórico Flyway. A V10 limita o vencimento legado a 168 horas da criação. A V11 marca as sessões existentes como revogadas, remove o identificador antigo e cria o índice dos hashes por família. O UUID da linha da sessão passa a ser o `sid` do JWT.
2. Autenticar a senha, confirmar a versão das credenciais sob lock compartilhado da conta e emitir os tokens na mesma transação. A troca de senha bloqueia a conta para escrita e revoga todas as sessões antes do commit.
3. Emitir access JWT HS256 com emissor, audiência, tipo, usuário, sessão, identificador único e expiração. O filtro verifica a assinatura e as claims, carrega a sessão ativa e associa o usuário à requisição. O acesso vence no primeiro prazo atingido entre 15 minutos e o vencimento da família.
4. Gerar 32 bytes de refresh com SecureRandom e codificar em Base64URL sem padding. O banco guarda o SHA-256 em `current_digest` e registra cada digest emitido em `tb_refresh_credentials`. O refresh em claro só trafega no cookie. A resposta de login e renovação usa `Cache-Control: no-store`.
5. Ao renovar, localizar a família pelo digest e obter `FOR UPDATE OF s`. Na mesma transação, validar prazo e revogação, substituir o digest corrente e inserir o novo vínculo. Um digest conhecido e substituído revoga a família antes da resposta 401. Um digest desconhecido recebe 401 sem afetar outras sessões. O prazo é fixo desde o login e o cookie recebe apenas os segundos restantes. A decisão de revogar no primeiro reuso dispensa uma janela de tolerância. [RFC 9700, seção 4.14.2](https://www.rfc-editor.org/rfc/rfc9700.html#section-4.14.2)
6. Atualizar o cliente e ativar a API e o frontend na mesma janela. O access fica na memória JavaScript. A proteção contra XSS continua importante, pois um script executado na origem pode agir como o usuário. O refresh fica em cookie HttpOnly, host-only por padrão, Secure e SameSite=Strict no perfil prod. O prefixo comum de refresh e logout é `/api/v1/auth`. O navegador também envia o cookie às demais rotas desse prefixo. Operações de escrita exigem o token CSRF. [OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

Credenciais inválidas, acesso expirado e refresh recusado retornam 401. Acesso negado e CSRF inválido retornam 403. Os handlers de segurança usam `application/problem+json`. Rejeições de origem durante o preflight são processadas pelo filtro CORS do Spring. [RFC 9457, sucessora da RFC 7807](https://www.rfc-editor.org/rfc/rfc9457.html)

### Limite de tentativas de login

Cinco senhas incorretas para o mesmo e-mail e IP, ou 50 para a mesma conta somando todos os IPs, bloqueiam novas tentativas por 15 minutos a partir da última falha contada. Durante o bloqueio, até a senha correta recebe 429, com `Retry-After` em segundos e o motivo em `detail`. Um login bem-sucedido zera os contadores. Falhas internas não contam. E-mails inexistentes seguem a mesma regra, para não revelar quais contas existem.

Ajuste com `LOGIN_MAX_ATTEMPTS`, `LOGIN_MAX_ATTEMPTS_PER_ACCOUNT` e `LOGIN_ATTEMPT_WINDOW`. Os contadores ficam na memória de cada instância e zeram ao reiniciar. Com várias réplicas, use um armazenamento compartilhado. Atrás de um proxy que não repassa o endereço do cliente de forma confiável, todos têm o mesmo IP, e o limite menor passa a valer por conta.

## 3. Código completo por arquivo

- **Persistência** — [RefreshToken.java](../src/main/java/com/wdenberg/task/domain/model/RefreshToken.java), [User.java](../src/main/java/com/wdenberg/task/domain/model/User.java), [RefreshTokenRepository.java](../src/main/java/com/wdenberg/task/domain/repository/RefreshTokenRepository.java), [UserRepository.java](../src/main/java/com/wdenberg/task/domain/repository/UserRepository.java).
- **Credenciais e sessões** — [AuthService.java](../src/main/java/com/wdenberg/task/service/AuthService.java), [AuthorizationService.java](../src/main/java/com/wdenberg/task/service/AuthorizationService.java), [RefreshTokenService.java](../src/main/java/com/wdenberg/task/service/RefreshTokenService.java), [TokenService.java](../src/main/java/com/wdenberg/task/infra/security/TokenService.java).
- **HTTP e Spring Security** — [AuthController.java](../src/main/java/com/wdenberg/task/controller/AuthController.java), [UserController.java](../src/main/java/com/wdenberg/task/controller/UserController.java), [DeviceController.java](../src/main/java/com/wdenberg/task/controller/DeviceController.java), [SecurityConfigurations.java](../src/main/java/com/wdenberg/task/infra/security/SecurityConfigurations.java), [SecurityFilter.java](../src/main/java/com/wdenberg/task/infra/security/SecurityFilter.java), [JwtAuthenticationEntryPoint.java](../src/main/java/com/wdenberg/task/infra/security/JwtAuthenticationEntryPoint.java), [CookieService.java](../src/main/java/com/wdenberg/task/infra/security/CookieService.java), [OpenApiConfig.java](../src/main/java/com/wdenberg/task/config/OpenApiConfig.java).
- **Contratos** — [AuthenticationRequest.java](../src/main/java/com/wdenberg/task/dto/AuthenticationRequest.java), [RegisterRequest.java](../src/main/java/com/wdenberg/task/dto/RegisterRequest.java), [TokenResponse.java](../src/main/java/com/wdenberg/task/dto/TokenResponse.java), [DeviceSessionResponse.java](../src/main/java/com/wdenberg/task/dto/DeviceSessionResponse.java), [UpdateProfileRequest.java](../src/main/java/com/wdenberg/task/dto/UpdateProfileRequest.java).
- **Configuração** — [application.yml](../src/main/resources/application.yml), [application-prod.yml](../src/main/resources/application-prod.yml), [application-dev.yml](../src/main/resources/application-dev.yml), [application-test.yml](../src/main/resources/application-test.yml), [.env.example](../.env.example).
- **Migração** — [V10__cap_existing_session_expiry.sql](../src/main/resources/db/migration/V10__cap_existing_session_expiry.sql), [V11__opaque_refresh_credentials.sql](../src/main/resources/db/migration/V11__opaque_refresh_credentials.sql).
- **Cliente Fetch** — [api-client.mjs](../frontend/api-client.mjs).

## 4. Testes

- O teste unitário verifica a duração de 15 minutos, a rejeição de JWT vencido e o mínimo de 32 bytes da chave HS256. [TokenServiceTest](../src/test/java/com/wdenberg/task/infra/security/TokenServiceTest.java)
- A integração usa HTTP real e PostgreSQL 16 via Testcontainers. Cobre refresh sem access, hash persistido, rejeição de credencial desconhecida, rotação, reuso de ancestral, duas rotações concorrentes, isolamento entre dispositivos, teto da família, logout, troca de senha, CSRF e CORS. [TaskIntegrationTest](../src/test/java/com/wdenberg/task/controller/TaskIntegrationTest.java)
- Os testes do cliente usam Fetch simulado para verificar fila, 401 atrasado, quantidade de retries, falha na renovação, logout e troca de sessão entre a requisição e sua repetição. [api-client.test.mjs](../frontend/api-client.test.mjs)

```bash
./mvnw clean verify
node --test frontend/api-client.test.mjs
```

## 5. Checklist de rollout

- [ ] Gerar um segredo independente por ambiente com `openssl rand -base64 48`. Guardar a saída no gerenciador de segredos em `JWT_SECRET`. Todas as réplicas da mesma API devem usar o mesmo valor. O serviço usa os bytes UTF-8 da variável e exige ao menos 32 bytes. Substituir qualquer valor público usado antes da migração. [RFC 7518, seção 3.2](https://www.rfc-editor.org/rfc/rfc7518.html#section-3.2)
- [ ] Configurar `SPRING_PROFILES_ACTIVE=prod`, HTTPS e `CORS_ALLOWED_ORIGINS` com as origens exatas. Usar frontend e API no mesmo site para o cookie Strict. O cliente envia `credentials: "include"` e o servidor habilita credenciais. Se houver proxy, obter o IP do cliente somente por infraestrutura confiável que normalize o endereço remoto.
- [ ] Configurar as variáveis `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` e `SPRING_DATASOURCE_PASSWORD`. Fazer backup e verificar o histórico Flyway. Para bancos anteriores à V8, conferir `LEGACY_TIME_ZONE` conforme o fuso de gravação original.
- [ ] Drenar as réplicas antigas antes da V11, aplicar a migração uma vez e publicar backend e frontend compatíveis. A V11 altera colunas usadas pela versão antiga. Todas as sessões anteriores exigirão novo login. Para rollback da versão anterior, planejar a restauração coordenada do banco e da aplicação.
- [ ] Validar no navegador de produção o login, o recarregamento da página, a renovação e o logout. Conferir Path, Secure, HttpOnly, SameSite e Cache-Control. Excluir cookies, Bearer, senhas e corpos de login/refresh da captura de logs ou APM.
- [ ] Acompanhar eventos de reuso, taxa de 401 no refresh, latência de autorização e tamanho do histórico de hashes. Programar a limpeza dos vínculos de famílias revogadas ou expiradas conforme a rotina de manutenção do PostgreSQL. A exclusão de uma sessão já remove os vínculos por cascata. Para conservar o histórico de dispositivos, a limpeza pode ser limitada aos hashes:

```sql
DELETE FROM tb_refresh_credentials c
USING tb_refresh_tokens s
WHERE c.session_id = s.id AND (s.revoked OR s.expiry_date <= CURRENT_TIMESTAMP);
```
