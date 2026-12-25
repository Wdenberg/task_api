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
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import java.time.LocalDateTime;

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

    private HttpHeaders login() {
        return client("").post().uri("/api/v1/auth/login").body(credentials).retrieve()
                .toBodilessEntity().getHeaders();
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
        var headers = login();
        access = cookie(headers, "ACCESS_TOKEN");
        refresh = cookie(headers, "REFRESH_TOKEN");
        restClient = client(access);
    }

    @Test
    void refreshWithoutAccessRotatesOnceAndRejectsWrongType() {
        assertThat(profile(anonymous)).isEqualTo(401);
        assertThat(profile(client(refresh.replace("REFRESH_TOKEN=", "ACCESS_TOKEN=")))).isEqualTo(401);
        var rotated = client(refresh).post().uri("/api/v1/auth/refresh").retrieve()
                .toBodilessEntity().getHeaders();
        assertThat(cookie(rotated, "REFRESH_TOKEN")).isNotEqualTo(refresh);
        assertThat(rotated.get(HttpHeaders.SET_COOKIE).stream().anyMatch(value ->
                value.contains("Path=/api/v1/auth") && value.contains("HttpOnly"))).isTrue();
        assertThat(profile(client(cookie(rotated, "ACCESS_TOKEN")))).isEqualTo(200);
        int status = client(refresh).post().uri("/api/v1/auth/refresh")
                .exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(401);
    }

    @Test
    void logoutOnlyRevokesCurrentSession() {
        var other = client(cookie(login(), "ACCESS_TOKEN"));
        client(refresh).post().uri("/api/v1/auth/logout").retrieve().toBodilessEntity();
        assertThat(profile(restClient)).isEqualTo(401);
        assertThat(profile(other)).isEqualTo(200);
        other.post().uri("/api/v1/auth/logout-all").retrieve().toBodilessEntity();
        assertThat(profile(other)).isEqualTo(401);
    }

    @Test
    void passwordChangeRevokesAllSessions() {
        var other = client(cookie(login(), "ACCESS_TOKEN"));
        restClient.put().uri("/api/v1/users/profile")
                .body(Map.of("name", "Teste", "email", credentials.get("email"), "password", "NovaSenha123"))
                .retrieve().toBodilessEntity();
        assertThat(profile(restClient)).isEqualTo(401);
        assertThat(profile(other)).isEqualTo(401);
    }

    @Test
    void csrfAndCors() {
        int status = anonymous.post().uri("/api/v1/auth/login").body(credentials)
                .exchange((req, res) -> res.getStatusCode().value());
        assertThat(status).isEqualTo(403);
        for (String origin : List.of("http://localhost:5173", "https://invalid.example")) {
            var result = anonymous.options().uri("/api/v1/tasks")
                    .header("Origin", origin).header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "X-XSRF-TOKEN, Content-Type")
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
                LocalDateTime.now().plusDays(5)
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
}