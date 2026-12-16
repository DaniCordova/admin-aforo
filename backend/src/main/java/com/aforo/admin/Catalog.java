package com.aforo.admin;

import static com.aforo.admin.Db.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

record Ref(UUID organizationId, UUID eventId) {
  Ref {
    check(organizationId != null && eventId != null, 422, "INVALID_REF");
  }

  static Ref of(Map<String, ?> m) {
    return new Ref(uuid(m.get("organization_id")), uuid(m.get("event_id")));
  }

  static Ref of(JsonNode n) {
    return new Ref(
      uuid(n.path("organization_id").asText()),
      uuid(n.path("event_id").asText())
    );
  }
}

@RestController
@RequestMapping("/api/v1")
class Catalog {

  record Cached(Instant time, JsonNode value) {}

  final Map<String, Cached> pages = Collections.synchronizedMap(
    new LinkedHashMap<>() {
      protected boolean removeEldestEntry(Map.Entry<String, Cached> oldest) {
        return size() > 128;
      }
    }
  );
  final Db d;
  final Environment env;
  final boolean stub;
  final RestClient http;
  final String base;
  final List<JsonNode> events = new ArrayList<>(),
    orgs = new ArrayList<>();

  Catalog(Db d, Environment env) {
    this.d = d;
    this.env = env;
    stub = "stub".equals(env.getProperty("admin.mode"));
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1000);
    factory.setReadTimeout(2000);
    http = RestClient.builder()
      .requestFactory(factory)
      .requestInterceptor((request, body, execution) -> {
        String id = org.slf4j.MDC.get("rid");
        if (id != null) request.getHeaders().set("X-Request-Id", id);
        return execution.execute(request, body);
      })
      .build();
    base = env.getRequiredProperty("admin.app") + "/api/v1/internal/platform/";
    if (!stub) {
      check("real".equals(env.getProperty("admin.mode")), 503, "UNKNOWN_MODE");
      for (String k : List.of("CLIENT_ID", "CLIENT_SECRET", "TOKEN_URL"))
        required(env.getRequiredProperty("AFORO_ADMIN_APP_" + k));
      check(
        !env.matchesProfiles("prod") ||
          (base.startsWith("https://") &&
            env
              .getRequiredProperty("AFORO_ADMIN_APP_TOKEN_URL")
              .startsWith("https://")),
        503,
        "HTTPS_REQUIRED"
      );
      return;
    }
    check(
      env.matchesProfiles("local | test") && !env.matchesProfiles("prod"),
      503,
      "STUB_FORBIDDEN"
    );
    int n = 0;
    for (String name : List.of("Foro del Norte", "Escena Pacífico")) {
      UUID id = UUID.nameUUIDFromBytes(
        name.getBytes(java.nio.charset.StandardCharsets.UTF_8)
      );
      orgs.add(
        d.json.valueToTree(
          Map.of(
            "organization_id",
            id,
            "name",
            name,
            "status",
            "ACTIVE",
            "event_count",
            4
          )
        )
      );
      for (String title : (n == 0
          ? List.of(
            "Luces del desierto",
            "Noche de jazz",
            "Horizonte indie",
            "Festival del sol"
          )
          : List.of(
            "Voces del mar",
            "Orquesta de cámara",
            "Sesión acústica",
            "Ritmos del sur"
          ))) {
        n++;
        events.add(
          d.json
            .createObjectNode()
            .put("organization_id", id.toString())
            .put("organization_name", name)
            .put("event_id", new UUID(1, n).toString())
            .put("name", title)
            .put("slug", "festival-" + n)
            .put("eligible", n != 4)
            .put("publication_status", n == 4 ? "DRAFT" : "PUBLISHED")
            .put("event_start_at", "2027-06-0" + n + "T20:00:00-07:00")
            .put("city", n <= 4 ? "Chihuahua" : "Mazatlán")
            .put("availability_status", n == 2 ? "SOLD_OUT" : "AVAILABLE")
            .put("category_name", "Música")
        );
      }
    }
  }

  String bearer() {
    var form = new LinkedMultiValueMap<String, String>();
    form.add("grant_type", "client_credentials");
    form.add("scope", "platform.catalog.read");
    return http
      .post()
      .uri(env.getRequiredProperty("AFORO_ADMIN_APP_TOKEN_URL"))
      .headers(h ->
        h.setBasicAuth(
          env.getRequiredProperty("AFORO_ADMIN_APP_CLIENT_ID"),
          env.getRequiredProperty("AFORO_ADMIN_APP_CLIENT_SECRET")
        )
      )
      .contentType(MediaType.APPLICATION_FORM_URLENCODED)
      .body(form)
      .retrieve()
      .body(JsonNode.class)
      .required("access_token")
      .asText();
  }

  <T> T safe(java.util.function.Supplier<T> work) {
    try {
      if (
        env.getProperty("admin.simulate-outage", Boolean.class, false)
      ) throw new IllegalStateException();
      return work.get();
    } catch (Exception ex) {
      throw new Failure(503, "APP_UNAVAILABLE");
    }
  }

  Map<Ref, JsonNode> resolve(Collection<Ref> refs) {
    var out = new LinkedHashMap<Ref, JsonNode>();
    var list = new ArrayList<>(new LinkedHashSet<>(refs));
    if (list.size() > 100) {
      for (int i = 0; i < list.size(); i += 100) out.putAll(
        resolve(list.subList(i, Math.min(i + 100, list.size())))
      );
      return out;
    }
    if (list.isEmpty()) return out;
    return safe(() -> {
      Iterable<JsonNode> data = stub
        ? events
        : http
          .post()
          .uri(base + "events/resolve")
          .headers(h -> h.setBearerAuth(bearer()))
          .body(Map.of("refs", list))
          .retrieve()
          .body(JsonNode.class)
          .required("content");
      for (var e : data) {
        Ref r = Ref.of(e);
        if (list.contains(r)) out.put(r, e);
      }
      if (!stub && out.size() != list.size()) throw new IllegalStateException();
      return out;
    });
  }

  JsonNode event(Ref r, boolean eligible) {
    var e = resolve(List.of(r)).get(r);
    check(
      e != null && !"NOT_FOUND".equals(e.path("status").asText()),
      404,
      "EVENT_NOT_FOUND"
    );
    check(!eligible || e.path("eligible").asBoolean(), 422, "EVENT_INELIGIBLE");
    return e;
  }

  @GetMapping("/events/{org}/{id}")
  Object detail(@PathVariable UUID org, @PathVariable UUID id) {
    return event(new Ref(org, id), false);
  }

  @GetMapping("/organizations/{id}")
  Object organization(@PathVariable UUID id) {
    var result = list(
      "organizations",
      Map.of("organization_id", id.toString()),
      0,
      1
    ).path("content");
    check(
      !result.isEmpty() &&
        uuid(result.get(0).path("organization_id").asText()).equals(id),
      404,
      "NOT_FOUND"
    );
    return result.get(0);
  }

  @GetMapping("/{kind:organizations|events}")
  JsonNode list(
    @PathVariable String kind,
    @RequestParam Map<String, String> params,
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size
  ) {
    check(page >= 0 && size >= 1 && size <= 100, 422, "INVALID_PAGE");
    var filters = new LinkedHashMap<String, String>();
    for (String key : List.of(
      "q",
      "organization_id",
      "eligible",
      "publication_status",
      "category_name",
      "city",
      "status"
    ))
      if (!params.getOrDefault(key, "").isBlank()) filters.put(
        key,
        params.get(key)
      );
    String key = hash(d.encode(List.of(kind, page, size, filters)));
    var cached = pages.get(key);
    Instant now = Instant.now();
    boolean stale = false;
    JsonNode response;
    if (
      cached != null &&
      cached
        .time()
        .plusSeconds(env.getProperty("admin.list-ttl", Long.class, 30L))
        .isAfter(now)
    ) {
      response = cached.value().deepCopy();
    } else try {
      response = safe(() -> {
        if (!stub) {
          var uri =
            org.springframework.web.util.UriComponentsBuilder.fromUriString(
              base + kind
            )
              .queryParam("page", page)
              .queryParam("size", size);
          filters.forEach(uri::queryParam);
          return http
            .get()
            .uri(uri.build().encode().toUri())
            .headers(h -> h.setBearerAuth(bearer()))
            .retrieve()
            .body(JsonNode.class);
        }
        var result = (kind.equals("events") ? events : orgs).stream()
          .filter(e ->
            filters
              .entrySet()
              .stream()
              .allMatch(k ->
                k.getKey().equals("q")
                  ? e
                    .toString()
                    .toLowerCase(Locale.ROOT)
                    .contains(k.getValue().toLowerCase(Locale.ROOT))
                  : e.path(k.getKey()).asText().equalsIgnoreCase(k.getValue())
              )
          )
          .toList();
        return d.json.<JsonNode>valueToTree(
          Map.of(
            "page",
            page,
            "size",
            size,
            "total_elements",
            result.size(),
            "total_pages",
            (result.size() + size - 1) / size,
            "content",
            result.stream().skip((long) page * size).limit(size).toList()
          )
        );
      });
      check(
        response != null &&
          response.path("content").isArray() &&
          response.has("total_elements"),
        503,
        "APP_UNAVAILABLE"
      );
      pages.put(key, new Cached(now, response.deepCopy()));
    } catch (Failure unavailable) {
      if (
        cached == null || !cached.time().plusSeconds(300).isAfter(now)
      ) throw unavailable;
      response = cached.value().deepCopy();
      stale = true;
    }
    ((com.fasterxml.jackson.databind.node.ObjectNode) response).put(
      "stale",
      stale
    ).put(
      "synced_at",
      pages.getOrDefault(key, new Cached(now, response)).time().toString()
    );
    if (kind.equals("events")) {
      var hidden = d.sql.queryForList(
        "select organization_id,event_id,hidden,revision from event_visibility_overrides"
      );
      for (var n : response.path("content"))
        for (var row : hidden)
          if (
            Ref.of(n).equals(Ref.of(row))
          ) ((com.fasterxml.jackson.databind.node.ObjectNode) n).put(
            "hidden",
            (boolean) row.get("hidden")
          ).put("visibility_revision", num(row.get("revision")));
    }
    return response;
  }
}
