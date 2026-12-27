package com.wdenberg.task.controller;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
class AuthFailureIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("api.security.token.secret", () -> "chave-exclusiva-de-teste-com-mais-de-32-bytes");
    }

    @Value("${local.server.port}")
    int port;
    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        String csrf = new ObjectMapper().readValue(send(request("/api/v1/auth/csrf")).body(), Map.class)
                .get("token").toString();
        return send(request(path).header("Content-Type", "application/json").header("X-XSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    @Test
    void databaseFailureOnLoginIsNotReportedAsInvalidCredentials() throws Exception {
        String login = "{\"email\":\"falha@example.com\",\"password\":\"Senha123!\"}";
        assertEquals(200, post("/api/v1/auth/register",
                "{\"name\":\"Falha\",\"email\":\"falha@example.com\",\"password\":\"Senha123!\"}").statusCode());

        jdbc.execute("ALTER TABLE tb_refresh_credentials RENAME TO tb_refresh_credentials_off");
        try {
            var response = post("/api/v1/auth/login", login);
            assertEquals(500, response.statusCode());
            assertFalse(response.body().contains("tb_refresh_credentials"), "não exponha detalhes do banco");
        } finally {
            jdbc.execute("ALTER TABLE tb_refresh_credentials_off RENAME TO tb_refresh_credentials");
        }
        assertEquals(200, post("/api/v1/auth/login", login).statusCode());
        assertEquals(401, post("/api/v1/auth/login", login.replace("Senha123!", "errada")).statusCode());
    }

    @Test
    void repeatedWrongPasswordsBlockOnlyThatAccount() throws Exception {
        for (String name : new String[]{"alvo", "outro"}) {
            assertEquals(200, post("/api/v1/auth/register", "{\"name\":\"Conta\",\"email\":\"" + name
                    + "@example.com\",\"password\":\"Senha123!\"}").statusCode());
        }
        String correct = "{\"email\":\"alvo@example.com\",\"password\":\"Senha123!\"}";
        for (int i = 0; i < 5; i++) {
            assertEquals(401, post("/api/v1/auth/login", correct.replace("Senha123!", "errada")).statusCode());
        }

        var blocked = post("/api/v1/auth/login", correct);

        assertEquals(429, blocked.statusCode());
        assertTrue(Long.parseLong(blocked.headers().firstValue("Retry-After").orElseThrow()) > 800);
        assertTrue(blocked.body().contains("15 minutos"), blocked.body());
        assertEquals(200, post("/api/v1/auth/login", correct.replace("alvo", "outro")).statusCode());
    }

    @Test
    void malformedJsonReturns400AndProtectedRoutesStay401() throws Exception {
        assertEquals(400, post("/api/v1/auth/login", "{").statusCode());
        assertEquals(401, send(request("/api/v1/users/profile")).statusCode());
        assertEquals(401, send(request("/error")).statusCode());
    }

    @Test
    void migrationRecreatesMissingCredentialsTable() {
        var config = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("reparo").placeholders(Map.of("legacyZone", "UTC"));
        config.target("11").load().migrate();
        jdbc.execute("DROP TABLE reparo.tb_refresh_credentials");

        config.target("latest").load().migrate();

        assertNotNull(jdbc.queryForObject("SELECT to_regclass('reparo.tb_refresh_credentials')::text", String.class));
        assertNotNull(jdbc.queryForObject("SELECT to_regclass('reparo.idx_refresh_credentials_session')::text",
                String.class));
    }
}
