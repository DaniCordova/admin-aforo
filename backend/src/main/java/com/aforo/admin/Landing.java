package com.aforo.admin;

import static com.aforo.admin.Db.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

record Placement(
  String section,
  UUID organizationId,
  UUID eventId,
  int position
) {
  Ref ref() {
    return new Ref(organizationId, eventId);
  }
}

record Draft(long expectedRevision, List<Placement> placements) {}

record Revision(long expectedRevision) {}

record Visibility(boolean hidden, String reason, long expectedRevision) {}

@RestController
@RequestMapping("/api/v1")
class Landing {

  final Db d;
  final Clock clock;
  final Catalog catalog;

  Landing(Db d, Clock clock, Catalog catalog) {
    this.d = d;
    this.clock = clock;
    this.catalog = catalog;
  }

  List<Map<String, Object>> sections() {
    return d.sql.queryForList(
      "select * from landing_sections order by display_order"
    );
  }

  List<Placement> draft() {
    return d.sql.query(
      "select * from landing_draft_placements order by section,position",
      (r, i) ->
        new Placement(
          r.getString("section"),
          uuid(r.getObject("organization_id")),
          uuid(r.getObject("event_id")),
          r.getInt("position")
        )
    );
  }

  List<Placement> decode(Object snapshot) {
    return Arrays.asList(
      d.json.convertValue(d.parse(snapshot), Placement[].class)
    );
  }

  long revision() {
    return d.count("select revision from landing_drafts where id=1");
  }

  void guard(long expected) {
    d.lock();
    check(expected == revision(), 409, "REVISION_CONFLICT");
  }

  @GetMapping("/landing")
  @Transactional(
    readOnly = true,
    isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ
  )
  public Object state() {
    return Map.of(
      "revision",
      revision(),
      "placements",
      draft(),
      "sections",
      sections(),
      "published_revision",
      published()
    );
  }

  long published() {
    return d.count(
      "select coalesce(max(version),0) from landing_versions join landing_state on published_version_id=landing_versions.id"
    );
  }

  void validate(List<Placement> items) {
    check(items != null && items.size() <= 100, 422, "INVALID_INPUT");
    var limits = new HashMap<String, Long>();
    sections().forEach(s ->
      limits.put(s.get("key").toString(), num(s.get("capacity")))
    );
    Set<Ref> refs = new LinkedHashSet<>();
    Map<String, Integer> next = new HashMap<>();
    for (var p : items) {
      check(refs.add(p.ref()), 422, "DUPLICATE_EVENT");
      check(
        p.position() == next.merge(p.section(), 1, Integer::sum) &&
          p.position() <= limits.getOrDefault(p.section(), 0L),
        422,
        "CAPACITY_EXCEEDED"
      );
    }
    var resolved = catalog.resolve(refs);
    for (var ref : refs) {
      var e = resolved.get(ref);
      check(e != null, 422, "EVENT_NOT_FOUND");
      check(e.path("eligible").asBoolean(), 422, "EVENT_INELIGIBLE");
    }
  }

  @PutMapping("/landing/draft")
  Object save(@RequestBody Draft b) {
    validate(b.placements());
    return replace(b, "draft");
  }

  Object replace(Draft b, String action) {
    return d.tx.execute(t -> {
      guard(b.expectedRevision());
      var previous = draft();
      d.sql.update("delete from landing_draft_placements where draft_id=1");
      for (var p : b.placements())
        d.sql.update(
          "insert into landing_draft_placements values(1,?,?,?,?)",
          p.organizationId(),
          p.eventId(),
          p.section(),
          p.position()
        );
      d.sql.update(
        "update landing_drafts set revision=revision+1,updated_by=?",
        d.actor()
      );
      d.audit(d.actor(), "landing." + action, 1, previous, b.placements());
      return Map.of("revision", revision());
    });
  }

  @PostMapping("/landing/publish")
  Object publish(@RequestBody Revision b) {
    var items = draft();
    return d.once(
      "publish",
      b,
      () -> validate(items),
      () -> {
        guard(b.expectedRevision());
        check(draft().equals(items), 409, "REVISION_CONFLICT");
        long prev = published();
        var version = d.one(
          "insert into landing_versions(snapshot,published_by) values(?::jsonb,?) returning id,version",
          d.encode(items),
          d.actor()
        );
        d.sql.update(
          "update landing_state set published_version_id=?",
          version.get("id")
        );
        d.audit(d.actor(), "landing.publish", version.get("id"), prev, version);
        return version;
      }
    );
  }

  @GetMapping("/landing/versions")
  Object versions(
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size
  ) {
    return d.page(
      "select id,version,published_by,published_at from landing_versions order by version desc",
      page,
      size
    );
  }

  @PostMapping("/landing/versions/{id}/restore")
  Object restore(@PathVariable UUID id, @RequestBody Revision b) {
    var items = decode(
      d
        .one("select snapshot from landing_versions where id=?", id)
        .get("snapshot")
    );
    return replace(new Draft(b.expectedRevision(), items), "restore");
  }

  @PutMapping("/events/{org}/{id}/visibility")
  void visibility(
    @PathVariable UUID org,
    @PathVariable UUID id,
    @RequestBody Visibility v
  ) {
    required(v.reason());
    catalog.event(new Ref(org, id), false);
    d.tx.executeWithoutResult(t -> {
      d.lock();
      var old = d.sql.queryForList(
        "select hidden,reason,revision from event_visibility_overrides where organization_id=? and event_id=?",
        org,
        id
      );
      check(
        (old.isEmpty() ? 0 : num(old.getFirst().get("revision"))) ==
          v.expectedRevision(),
        409,
        "REVISION_CONFLICT"
      );
      d.sql.update(
        "insert into event_visibility_overrides values(?,?,?,?,1,?,now()) on conflict(organization_id,event_id) do update set hidden=excluded.hidden,reason=excluded.reason,actor=excluded.actor,updated_at=now(),revision=event_visibility_overrides.revision+1",
        org,
        id,
        v.hidden(),
        v.reason(),
        d.actor()
      );
      d.audit(d.actor(), "landing.visibility", org + "/" + id, old, v);
    });
  }

  @GetMapping("/dashboard")
  Object dashboard() {
    var data = new LinkedHashMap<String, Object>();
    data.put("updated_at", clock.instant());
    data.put("revision", revision());
    data.put("published_revision", published());
    data.put("promotions", d.count("select count(*) from promotions"));
    try {
      for (String kind : List.of("events", "organizations")) {
        var dataPage = catalog.list(kind, Map.of(), 0, 1);
        check(!dataPage.path("stale").asBoolean(), 503, "APP_UNAVAILABLE");
        data.put(kind, dataPage.required("total_elements"));
      }
      data.put("composition", composition());
      data.put("available", true);
    } catch (Failure e) {
      data.put("available", false);
    }
    return data;
  }

  @PostMapping("/landing/preview")
  Object preview(@RequestBody Draft b) {
    validate(b.placements());
    return compose(b.placements());
  }

  @GetMapping("/internal/landing/composition")
  Object composition() {
    return compose(null);
  }

  long epoch() {
    return d.count("select epoch from landing_state");
  }

  Object compose(List<Placement> preview) {
    Instant now = clock.instant(),
      until = now.plusSeconds(30);
    long start = epoch(),
      version = published();
    var items = preview != null
      ? preview
      : version == 0
        ? List.<Placement>of()
        : decode(
          d
            .one(
              "select snapshot from landing_versions where version=?",
              version
            )
            .get("snapshot")
        );
    Set<Ref> excluded = new LinkedHashSet<>();
    d.sql
      .queryForList(
        "select organization_id,event_id from event_visibility_overrides where hidden order by organization_id,event_id"
      )
      .forEach(m -> excluded.add(Ref.of(m)));
    var active = new LinkedHashMap<Ref, Map<String, Object>>();
    for (var c : d.sql.queryForList(
      "select * from promotions where operational_status='ENABLED' and payment_status<>'PENDING' and ends_at>? order by starts_at,id",
      Timestamp.from(now)
    )) {
      Instant from = ((Timestamp) c.get("starts_at")).toInstant(),
        to = ((Timestamp) c.get("ends_at")).toInstant();
      if (from.isAfter(now)) {
        if (from.isBefore(until)) until = from;
        break;
      }
      if (to.isBefore(until)) until = to;
      active.put(Ref.of(c), c);
    }
    var refs = new LinkedHashSet<>(active.keySet());
    items.forEach(p -> refs.add(p.ref()));
    refs.removeAll(excluded);
    var resolved = catalog.resolve(refs);
    resolved
      .entrySet()
      .removeIf(
        e ->
          !e.getValue().path("eligible").asBoolean() ||
          !e.getValue().path("slug").isTextual()
      );
    List<Object> result = new ArrayList<>();
    for (var s : sections()) {
      String key = s.get("key").toString();
      int cap = (int) num(s.get("capacity"));
      var slots = new TreeMap<Integer, Ref>();
      active.forEach((r, c) -> {
        if (
          resolved.containsKey(r) &&
          key.equals(c.get("tier").equals("PREMIUM") ? "HERO" : "FEATURED")
        ) slots.put((int) num(c.get("position")), r);
      });
      int pos = 1;
      for (var p : items) {
        if (
          !key.equals(p.section()) ||
          !resolved.containsKey(p.ref()) ||
          active.containsKey(p.ref()) ||
          excluded.contains(p.ref())
        ) continue;
        while (slots.containsKey(pos)) pos++;
        if (pos > cap) break;
        slots.put(pos++, p.ref());
      }
      List<Object> cards = new ArrayList<>();
      for (Ref r : slots.values())
        if (excluded.add(r)) cards.add(
          Map.of(
            "organization_id",
            r.organizationId(),
            "event_id",
            r.eventId(),
            "slug",
            resolved.get(r).get("slug").asText(),
            "position",
            cards.size() + 1,
            "sponsored",
            active.containsKey(r) && "PAID".equals(active.get(r).get("origin"))
          )
        );
      var section = new LinkedHashMap<String, Object>();
      section.put("key", key);
      section.put("layout", s.get("layout"));
      section.put("capacity", key.equals("UPCOMING") ? null : cap);
      section.put("items", cards);
      result.add(section);
    }
    check(
      epoch() == start && clock.instant().isBefore(until),
      503,
      "STALE_COMPOSITION"
    );
    return Map.of(
      "schema_version",
      1,
      "published_revision",
      version,
      "generated_at",
      now,
      "valid_until",
      until,
      "sections",
      result,
      "excluded_event_refs",
      excluded
    );
  }
}
