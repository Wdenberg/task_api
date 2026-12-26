package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.TaskPriority;
import com.wdenberg.task.domain.model.TaskStatus;
import com.wdenberg.task.dto.TaskCreteRequest;
import com.wdenberg.task.dto.TaskResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.wdenberg.task.TaskApplicationTests;
import org.springframework.http.HttpHeaders;
import java.util.List;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.core.io.ByteArrayResource;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import java.time.Instant;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.auth0.jwt.JWT;
import com.wdenberg.task.dto.TokenResponse;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

class TaskIntegrationTest extends TaskApplicationTests {

    @LocalServerPort
    private int port;

    private RestClient restClient;

    private RestClient anonymous;
    private String csrfCookie;
    private String csrf;
    private String access;
    private String refresh;
    private Map<String, String> credentials;

    private String cookie(HttpHeaders headers, String name) {
        return headers.get(HttpHeaders.SET_COOKIE).stream()
                .filter(value -> value.startsWith(name + "="))
                .findFirst().orElseThrow().split(";")[0];
    }

    private RestClient client(String cookies) {
        return anonymous.mutate().defaultHeader("Cookie", csrfCookie + "; " + cookies)
                .defaultHeader("X-XSRF-TOKEN", csrf).build();
    }

    private RestClient bearer(String token) {
        return client("").mutate().defaultHeader("Authorization", "Bearer " + token).build();
    }

    private ResponseEntity<TokenResponse> login() {
        return client("").post().uri("/api/v1/auth/login").body(credentials).retrieve()
                .toEntity(TokenResponse.class);
    }

    private int profile(RestClient client) {
        return client.get().uri("/api/v1/users/profile")
                .exchange((req, res) -> res.getStatusCode().value());
    }

    @BeforeEach
    void setup() {
        anonymous = RestClient.builder().baseUrl("http://localhost:" + port).build();
        var bootstrap = anonymous.get().uri("/api/v1/auth/csrf").retrieve().toEntity(Map.class);
        csrfCookie = cookie(bootstrap.getHeaders(), "XSRF-TOKEN");
        csrf = (String) bootstrap.getBody().get("token");
        String email = UUID.randomUUID() + "@example.org";
        credentials = Map.of("email", email, "password", "SenhaTeste123");
        client("").post().uri("/api/v1/auth/register")
                .body(Map.of("email", email, "password", "SenhaTeste123", "name", "Teste"))
                .retrieve().toBodilessEntity();
        var login = login();
        access = login.getBody().accessToken();
        refresh = cookie(login.getHeaders(), "REFRESH_TOKEN");
        restClient = bearer(access);
    }

    @Test
    void convertsDeadlineToUtcAndPreservesItAfterReload() {
        var created = restClient.post().uri("/api/v1/tasks")
                .body(Map.of("title", "Prazo em UTC", "description", "Teste de fuso",
                        "priority", "HIGH", "dueDate", "2099-01-10T23:30:00-03:00"))
                .retrieve().body(Map.class);
        assertThat(created.get("dueDate")).isEqualTo("2099-01-11T02:30:00Z");
        var loaded = restClient.get().uri("/api/v1/tasks/{id}", created.get("id"))
                .retrieve().body(Map.class);
        assertThat(loaded.get("dueDate")).isEqualTo(created.get("dueDate"));
        assertThat(loaded.get("createdAt").toString()).endsWith("Z");
    }

    @Test
    void refreshWithoutAccessRotatesOnceAndRejectsWrongType() {
        assertThat(profile(anonymous)).isEqualTo(401);
        assertThat(profile(client("ACCESS_TOKEN=" + access))).isEqualTo(401);
        assertThat(profile(bearer(refresh.substring("REFRESH_TOKEN=".length())))).isEqualTo(401);
        var rotated = client(refresh).post().uri("/api/v1/auth/refresh").retrieve()
                .toEntity(TokenResponse.class);
        String successor = cookie(rotated.getHeaders(), "REFRESH_TOKEN");
        assertThat(successor).matches("REFRESH_TOKEN=[A-Za-z0-9_-]{43}").isNotEqualTo(refresh);
        assertThat(rotated.getHeaders().getCacheControl()).contains("no-store");
        assertThat(rotated.getHeaders().get(HttpHeaders.SET_COOKIE).stream().anyMatch(value ->
                value.contains("Path=/api/v1/auth") && value.contains("HttpOnly"))).isTrue();
        assertThat(profile(bearer(rotated.getBody().accessToken()))).isEqualTo(200);
        // Um ancestral de duas gerações também deve revogar o descendente.
        var latest = client(successor).post().uri("/api/v1/auth/refresh").retrieve().body(TokenResponse.class);
        int status = client(refresh).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(401);
        assertThat(profile(bearer(latest.accessToken()))).isEqualTo(401);
    }

    @Test
    void concurrentUseOfSameRefreshRevokesOnlyThatSession() throws Exception {
        var other = bearer(login().getBody().accessToken());
        var start = new CountDownLatch(1);
        var calls = java.util.stream.IntStream.range(0, 2).mapToObj(i ->
                CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    return client(refresh).post().uri("/api/v1/auth/refresh")
                            .exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
                                    .headers(res.getHeaders()).body(res.getStatusCode().is2xxSuccessful()
                                            ? res.bodyTo(TokenResponse.class) : null));
                })).toList();
        start.countDown();
        var first = calls.get(0).get(10, TimeUnit.SECONDS);
        var second = calls.get(1).get(10, TimeUnit.SECONDS);
        assertThat(List.of(first.getStatusCode().value(), second.getStatusCode().value()).stream()
                .sorted().toList()).isEqualTo(List.of(200, 401));
        var winner = first.getStatusCode().is2xxSuccessful() ? first : second;
        assertThat(profile(bearer(winner.getBody().accessToken()))).isEqualTo(401);
        int status = client(cookie(winner.getHeaders(), "REFRESH_TOKEN")).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(401);
        assertThat(profile(other)).isEqualTo(200);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void rotationNearSessionDeadlineCapsBothTokensAndCookies() {
        var sessionId = UUID.fromString(JWT.decode(access).getClaim("sid").asString());
        long ttl = jdbc.queryForObject("select extract(epoch from expiry_date - created_at)::bigint "
                + "from tb_refresh_tokens where id = ?", Long.class, sessionId);
        assertThat(ttl).isBetween(604798L, 604800L);
        var deadline = Instant.now().plusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        jdbc.update("update tb_refresh_tokens set expiry_date = ? where id = ?",
                java.sql.Timestamp.from(deadline), sessionId);

        var rotated = client(refresh).post().uri("/api/v1/auth/refresh").retrieve().toEntity(TokenResponse.class);
        String accessToken = rotated.getBody().accessToken();
        assertThat(JWT.decode(accessToken).getExpiresAtAsInstant()).isEqualTo(deadline);
        var header = rotated.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(java.net.HttpCookie.parse(header).getFirst().getMaxAge()).isBetween(1L, 60L);

        jdbc.update("update tb_refresh_tokens set expiry_date = CURRENT_TIMESTAMP where id = ?", sessionId);
        assertThat(profile(bearer(accessToken))).isEqualTo(401);
        int status = client(cookie(rotated.getHeaders(), "REFRESH_TOKEN")).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(401);
    }

    @Test
    void logoutOnlyRevokesCurrentSession() {
        var other = bearer(login().getBody().accessToken());
        client(refresh).post().uri("/api/v1/auth/logout").retrieve().toBodilessEntity();
        assertThat(profile(restClient)).isEqualTo(401);
        assertThat(profile(other)).isEqualTo(200);
        other.post().uri("/api/v1/auth/logout-all").retrieve().toBodilessEntity();
        assertThat(profile(other)).isEqualTo(401);
    }

    @Test
    void bearerOnlyLogoutAlsoRevokesRefresh() {
        restClient.post().uri("/api/v1/auth/logout").retrieve().toBodilessEntity();
        assertThat(profile(restClient)).isEqualTo(401);
        var problem = client(refresh).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.bodyTo(ProblemDetail.class));
        assertThat(problem.getStatus()).isEqualTo(401);
    }

    @Test
    void unknownRefreshCannotRevokeAndOnlyDigestIsStored() {
        var id = UUID.fromString(JWT.decode(access).getClaim("sid").asString());
        String raw = refresh.substring("REFRESH_TOKEN=".length());
        assertThat(jdbc.queryForObject("""
                select count(*) from tb_refresh_credentials c join tb_refresh_tokens s on s.id = c.session_id
                where s.id = ? and s.current_digest = c.digest and c.digest = encode(sha256(convert_to(?, 'UTF8')), 'hex')
                """, Integer.class, id, raw)).isEqualTo(1);
        var problem = client("REFRESH_TOKEN=" + "a".repeat(43)).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.bodyTo(ProblemDetail.class));
        assertThat(problem.getStatus()).isEqualTo(401);
        assertThat(profile(restClient)).isEqualTo(200);
    }

    @Test
    void passwordChangeRevokesAllSessions() {
        var other = bearer(login().getBody().accessToken());
        restClient.put().uri("/api/v1/users/profile")
                .body(Map.of("name", "Teste", "email", credentials.get("email"), "password", "NovaSenha123"))
                .retrieve().toBodilessEntity();
        assertThat(profile(restClient)).isEqualTo(401);
        assertThat(profile(other)).isEqualTo(401);
    }

    @Test
    void csrfAndCors() {
        var forbidden = anonymous.post().uri("/api/v1/auth/login").body(credentials)
                .exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
                        .headers(res.getHeaders()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(forbidden.getBody().getStatus()).isEqualTo(403);
        assertThat(forbidden.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        var denied = client("").post().uri("/api/v1/auth/login")
                .body(Map.of("email", "missing@example.org", "password", "wrong-password"))
                .exchange((req, res) -> res.bodyTo(ProblemDetail.class));
        assertThat(denied.getStatus()).isEqualTo(401);
        for (String origin : List.of("http://localhost:5173", "https://invalid.example")) {
            var result = anonymous.options().uri("/api/v1/tasks")
                    .header("Origin", origin).header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "X-XSRF-TOKEN, Content-Type, Authorization")
                    .exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
                            .headers(res.getHeaders()).build());
            if (origin.equals("http://localhost:5173")) {
                assertThat(result.getHeaders().getAccessControlAllowOrigin()).isEqualTo(origin);
                assertThat(result.getHeaders().getAccessControlAllowCredentials()).isTrue();
            } else {
                assertThat(result.getStatusCode().value()).isEqualTo(403);
            }
        }
    }

    @Test
    @DisplayName("Deve realizar ciclo completo CRUD na API REST utilizando PostgreSQL real no Docker")
    void shouldPerformCrudOperationsSuccessfully() {

        // Criar tarefa
        TaskCreteRequest createRequest = new TaskCreteRequest(
                "Integrar com Docker",
                "Subir aplicação e banco em containers via Docker Compose",
                TaskPriority.HIGH,
                Instant.now().plus(Duration.ofDays(5))
        );

        TaskResponse createdTask = restClient.post()
                .uri("/api/v1/tasks")
                .body(createRequest)
                .retrieve()
                .body(TaskResponse.class);

        assertThat(createdTask).isNotNull();
        assertThat(createdTask.title())
                .isEqualTo("Integrar com Docker");
        assertThat(createdTask.status())
                .isEqualTo(TaskStatus.PENDING);
        assertThat(createdTask.priority())
                .isEqualTo(TaskPriority.HIGH);

        var taskId = createdTask.id();

        assertThat(taskId).isNotNull();

        // Buscar tarefa criada
        TaskResponse foundTask = restClient.get()
                .uri("/api/v1/tasks/{id}", taskId)
                .retrieve()
                .body(TaskResponse.class);

        assertThat(foundTask).isNotNull();
        assertThat(foundTask.id())
                .isEqualTo(taskId);

        // Completar tarefa
        TaskResponse completedTask = restClient.patch()
                .uri("/api/v1/tasks/{id}/complete", taskId)
                .retrieve()
                .body(TaskResponse.class);

        assertThat(completedTask).isNotNull();
        assertThat(completedTask.status())
                .isEqualTo(TaskStatus.COMPLETED);

        // Deletar tarefa
        ResponseEntity<Void> deleteResponse = restClient.delete()
                .uri("/api/v1/tasks/{id}", taskId)
                .retrieve()
                .toBodilessEntity();

        assertThat(deleteResponse.getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);

        // Validar que não existe mais
        ResponseEntity<Void> notFoundResponse = restClient.get()
                .uri("/api/v1/tasks/{id}", taskId)
                .exchange((request, response) ->
                        ResponseEntity.status(response.getStatusCode())
                                .build()
                );

        assertThat(notFoundResponse.getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    private static final String PHOTO = "/api/v1/users/profile/photo";

    private int upload(RestClient.RequestBodySpec request, byte[] data) {
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("file", new ByteArrayResource(data) {
            @Override public String getFilename() { return "foto.png"; }
        });
        return request.contentType(MediaType.MULTIPART_FORM_DATA).body(body)
                .exchange((req, res) -> res.getStatusCode().value());
    }

    @Test
    void managesPrivatePhotoAndRejectsInvalidReplacement() throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        byte[] png = output.toByteArray();
        output.reset();
        ImageIO.write(image, "jpeg", output);
        byte[] jpeg = output.toByteArray();
        var owner = restClient;
        assertThat(upload(owner.put().uri(PHOTO), png)).isEqualTo(404);
        assertThat(upload(owner.post().uri(PHOTO), png)).isEqualTo(201);
        assertThat(upload(owner.post().uri(PHOTO), png)).isEqualTo(409);
        assertThat(owner.get().uri("/api/v1/users/profile").retrieve().body(Map.class).get("photoUrl"))
                .isEqualTo(PHOTO);
        assertThat(upload(owner.put().uri(PHOTO), new byte[]{1, 2, 3})).isEqualTo(415);
        assertThat(upload(owner.put().uri(PHOTO), new byte[15 * 1024 * 1024 + 1])).isEqualTo(413);
        var kept = owner.get().uri(PHOTO).retrieve().toEntity(byte[].class);
        assertThat(kept.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(kept.getBody())).getWidth()).isEqualTo(2);
        // JPEG válido completado até 14 MB: abaixo do limite de envio e acima do limite da coluna.
        assertThat(upload(owner.put().uri(PHOTO), java.util.Arrays.copyOf(jpeg, 14 * 1024 * 1024))).isEqualTo(204);
        setup(); // Segunda conta com cookies próprios
        int status = restClient.get().uri(PHOTO).exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(404);
        assertThat(upload(restClient.put().uri(PHOTO), png)).isEqualTo(404);
        var response = owner.get().uri(PHOTO).retrieve().toEntity(byte[].class);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(response.getBody())).getWidth()).isEqualTo(2);
        owner.delete().uri(PHOTO).retrieve().toBodilessEntity();
        status = owner.get().uri(PHOTO).exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(404);
    }
}
