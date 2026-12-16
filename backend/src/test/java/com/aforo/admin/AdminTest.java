package com.aforo.admin;

import static com.aforo.admin.Db.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.servlet.http.Cookie;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.mail.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.*;
import org.testcontainers.containers.*;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.junit.jupiter.Container;

@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc(
  printOnlyOnFailure = false,
  print = org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE
)
@Testcontainers
@ActiveProfiles("test")
@SpringBootTest(
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties = {
    "admin.mode=stub",
    "server.servlet.session.cookie.secure=false",
    "springdoc.api-docs.enabled=true",
    "spring.flyway.create-schemas=true",
    "spring.datasource.hikari.connection-init-sql=SET search_path TO aforoadm",
    "management.health.mail.enabled=false",
  }
)
class AdminTest {

  @Container
  static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(
    "postgres:16-alpine"
  );

  @Container
  static GenericContainer<?> cache = new GenericContainer<>(
    "redis:7-alpine"
  ).withExposedPorts(6379);

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("AFORO_ADMIN_SERVICE_ISSUER", () -> Issuer.url);
    r.add("AFORO_ADMIN_SERVICE_AUDIENCE", () -> "admin");
    r.add("spring.datasource.url", pg::getJdbcUrl);
    r.add("spring.datasource.username", pg::getUsername);
    r.add("spring.datasource.password", pg::getPassword);
    r.add("spring.data.redis.port", () -> cache.getMappedPort(6379));
    r.add("admin.key", () ->
      Base64.getEncoder().encodeToString(
        hash(random()).substring(0, 32).getBytes()
      )
    );
  }

  @Autowired
  Db db;

  @Autowired
  TestRestTemplate http;

  @Autowired
  MockMvc mvc;

  @org.springframework.test.context.bean.override.mockito.MockitoBean
  org.springframework.mail.javamail.JavaMailSender sender;

  Cookie cookie;
  String csrf;
  String key;

  MvcResult call(String verb, String path, Object body, int status)
    throws Exception {
    var builder = request(
      org.springframework.http.HttpMethod.valueOf(verb),
      path.startsWith("/v3") ? path : "/api/v1" + path
    );
    if (cookie != null) builder.cookie(cookie);
    if (csrf != null) builder.header("X-CSRF-TOKEN", csrf);
    if (body != null) builder
      .contentType("application/json")
      .content(db.encode(body))
      .header("Idempotency-Key", key == null ? random() : key);
    var result = mvc.perform(builder).andReturn();
    var response = result.getResponse();
    if (response.getCookie("AFOROADM") != null) cookie = response.getCookie(
      "AFOROADM"
    );
    assertEquals(
      status,
      response.getStatus(),
      path + " " + result.getResolvedException()
    );
    return result;
  }

  com.fasterxml.jackson.databind.JsonNode getJson(String path)
    throws Exception {
    return db.parse(
      call("GET", path, null, 200).getResponse().getContentAsString()
    );
  }

  @org.springframework.boot.test.web.server.LocalServerPort
  int port;

  @Autowired
  Identity identity;

  @Autowired
  Catalog catalog;

  @Test
  void workflow() throws Exception {
    db.tx.executeWithoutResult(t ->
      identity.invite(
        null,
        new Identity.Invite("qa@example.org", "QA", "PLATFORM_ADMIN")
      )
    );
    var msg = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(sender).send(msg.capture());
    String token = msg.getValue().getText().split("#")[1];
    csrf = getJson("/auth/csrf").get("token").asText();
    String password = "Aa1!"+random();
    var activation = db.parse(
      call(
        "POST",
        "/auth/activate",
        Map.of("token", token, "password", password),
        200
      )
        .getResponse()
        .getContentAsString()
    );
    assertFalse(activation.has("secret"));
    csrf = getJson("/auth/csrf").get("token").asText();
    var me = getJson("/auth/me");
    assertEquals("PLATFORM_ADMIN", me.get("role").asText());
    call(
      "POST",
      "/users/" + me.get("id").asText() + "/deactivate",
      Map.of("expected_revision", 1),
      409
    );
    getJson("/dashboard");
    getJson("/organizations");
    getJson("/events");
    getJson("/audit-logs");
    var e = Ref.of(catalog.events.getFirst());
    var draft = new Draft(
      0,
      List.of(new Placement("HERO", e.organizationId(), e.eventId(), 1))
    );
    var barrier = new java.util.concurrent.CyclicBarrier(2);
    java.util.concurrent.Callable<Integer> write = () -> {
      barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
      return mvc
        .perform(
          put("/api/v1/landing/draft")
            .cookie(cookie)
            .header("X-CSRF-TOKEN", csrf)
            .contentType("application/json")
            .content(db.encode(draft))
        )
        .andReturn()
        .getResponse()
        .getStatus();
    };
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var first = pool.submit(write);
      var second = pool.submit(write);
      assertEquals(
        Set.of(200, 409),
        new HashSet<>(List.of(first.get(), second.get()))
      );
    }
    call("PUT", "/landing/draft", draft, 409);
    call("POST", "/landing/publish", new Revision(1), 200);
    var now = Instant.now();
    var c = new Campaign(
      e.organizationId(),
      e.eventId(),
      "FEATURED",
      "PAID",
      1,
      now.minusSeconds(60),
      now.plusSeconds(600),
      java.math.BigDecimal.TEN,
      "MXN",
      "privado",
      0
    );
    key = random();
    var created = call("POST", "/promotions", c, 200);
    call("POST", "/promotions", c, 200);
    key = null;
    call("POST", "/promotions", c, 409);
    String id = db
      .parse(created.getResponse().getContentAsString())
      .get("id")
      .asText();
    assertEquals(
      1,
      getJson("/dashboard").at("/composition/sections/0/items").size()
    );
    call(
      "PUT",
      "/promotions/" + id + "/payment",
      new Payment(1, "PAID", "test", now),
      200
    );
    var live = getJson("/dashboard").get("composition");
    assertTrue(live.at("/sections/1/items/0/sponsored").asBoolean());
    assertFalse(live.toString().contains("privado"));
    assertEquals(1, live.get("excluded_event_refs").size());
    call(
      "PUT",
      "/events/" + e.organizationId() + "/" + e.eventId() + "/visibility",
      new Visibility(true, "QA", 0),
      200
    );
    assertEquals(
      0,
      getJson("/dashboard").at("/composition/sections/1/items").size()
    );
    call("POST", "/promotions/" + id + "/pause", new Transition(2, "QA"), 200);
    getJson("/promotions");
    getJson("/landing/versions");
    var spec = getJson("/v3/api-docs");
    assertTrue(spec.has("paths"));
    java.nio.file.Files.writeString(
      java.nio.file.Path.of("target/admin.openapi.json"),
      spec.toPrettyString()
    );
    db.sql.update(
      "update user_roles set role='AUDITOR' where user_id=?",
      uuid(me.path("id").asText())
    );
    call("PUT", "/landing/draft", draft, 403);
    call("GET", "/users", null, 403);
    db.sql.update(
      "update user_roles set role='CONTENT_MANAGER' where user_id=?",
      uuid(me.path("id").asText())
    );
    call(
      "PUT",
      "/promotions/" + id + "/payment",
      new Payment(3, "PAID", "test", now),
      403
    );
    db.sql.update(
      "update user_roles set role='PLATFORM_ADMIN' where user_id=?",
      uuid(me.path("id").asText())
    );
    call("POST", "/auth/logout", Map.of(), 200);
    call("GET", "/auth/me", null, 401);
    csrf = getJson("/auth/csrf").get("token").asText();
    call("POST","/auth/login",Map.of("email","qa@example.org","password","incorrect"),401);
    call("GET","/dashboard",null,401);
    call("POST","/auth/login",Map.of("email","QA@example.org","password",password),200);
    call("GET","/dashboard",null,200);
    if (Boolean.getBoolean("admin.e2e")) {
      clearInvocations(sender);
      db.tx.executeWithoutResult(t ->
        identity.invite(
          null,
          new Identity.Invite("editor@example.org", "Editor", "CONTENT_MANAGER")
        )
      );
      verify(sender).send(msg.capture());
      ProcessBuilder builder = new ProcessBuilder(
        "node",
        "node_modules/@playwright/test/cli.js",
        "test",
        "--reporter=line"
      );
      builder.directory(new java.io.File("../frontend"));
      builder.environment().put("ADMIN_TEST_BASE", "http://127.0.0.1:" + port);
      builder
        .environment()
        .put("ADMIN_TEST_INVITE", msg.getValue().getText().split("#")[1]);
      builder
        .redirectErrorStream(true)
        .redirectOutput(new java.io.File("target/e2e.log"));
      var process = builder.start();
      assertTrue(process.waitFor(90, java.util.concurrent.TimeUnit.SECONDS));
      assertEquals(0, process.exitValue());
    }
  }

  @AfterAll
  static void closeIssuer() {
    Issuer.server.stop(0);
  }

  @Test
  void machineIdentity() throws Exception {
    String path = "/api/v1/internal/landing/composition";
    mvc
      .perform(
        get(path).header(
          "Authorization",
          "Bearer " + Issuer.token("other", "landing.read")
        )
      )
      .andExpect(status().isUnauthorized());
    mvc
      .perform(
        get(path).header(
          "Authorization",
          "Bearer " + Issuer.token("admin", "other")
        )
      )
      .andExpect(status().isForbidden());
    mvc
      .perform(
        get(path).header(
          "Authorization",
          "Bearer " + Issuer.token("admin", "landing.read")
        )
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.schema_version").value(1))
      .andExpect(jsonPath("$.sections.length()").value(3));
    mvc
      .perform(
        get("/api/v1/dashboard").header(
          "Authorization",
          "Bearer " + Issuer.token("admin", "landing.read")
        )
      )
      .andExpect(status().isUnauthorized());
  }

  @Test
  void protectedRoutes() {
    assertEquals(
      200,
      http
        .getForEntity("/api/v1/auth/csrf", String.class)
        .getStatusCode()
        .value()
    );
    assertEquals(
      401,
      http
        .getForEntity("/api/v1/dashboard", String.class)
        .getStatusCode()
        .value()
    );
    assertEquals(
      403,
      http
        .postForEntity("/api/v1/auth/login", Map.of(), String.class)
        .getStatusCode()
        .value()
    );
    assertTrue(
      http
        .getForEntity("/api/v1/internal/landing/composition", String.class)
        .getStatusCode()
        .is4xxClientError()
    );
    assertEquals(3, db.count("select count(*) from roles"));
  }
}
