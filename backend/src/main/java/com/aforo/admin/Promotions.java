package com.aforo.admin;

import static com.aforo.admin.Db.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

record Campaign(
  UUID organizationId,
  UUID eventId,
  String tier,
  String origin,
  int position,
  Instant startsAt,
  Instant endsAt,
  BigDecimal amount,
  String currency,
  String notes,
  long expectedRevision
) {
  Ref ref() {
    return new Ref(organizationId, eventId);
  }
}

record Transition(long expectedRevision, String reason) {}

record Payment(
  long expectedRevision,
  String status,
  String reference,
  Instant paidAt
) {}

@RestController
@RequestMapping("/api/v1/promotions")
class Promotions {

  final Db d;
  final Catalog catalog;
  final Clock clock;

  Promotions(Db d, Catalog catalog, Clock clock) {
    this.d = d;
    this.catalog = catalog;
    this.clock = clock;
  }

  static String state(Map<String, Object> row, Instant now) {
    String status = row.get("operational_status").toString();
    if (status.equals("CANCELLED")) return status;
    if (
      !now.isBefore(((Timestamp) row.get("ends_at")).toInstant())
    ) return "FINISHED";
    if (status.equals("PAUSED")) return status;
    if (
      now.isBefore(((Timestamp) row.get("starts_at")).toInstant())
    ) return "SCHEDULED";
    return "PENDING".equals(row.get("payment_status"))
      ? "PENDING_PAYMENT"
      : "ACTIVE";
  }

  Map<String, Object> row(UUID id) {
    return d.one("select * from promotions where id=?", id);
  }

  void decorate(List<Map<String, Object>> rows) {
    Instant now = clock.instant();
    List<Ref> active = new ArrayList<>();
    for (var m : rows) {
      String s = state(m, now);
      m.put("effective_status", s);
      m.put("delivery_status", "INACTIVE");
      if (s.equals("ACTIVE")) active.add(Ref.of(m));
    }
    if (active.isEmpty()) return;
    var hidden = d.sql
      .queryForList(
        "select organization_id,event_id from event_visibility_overrides where hidden"
      )
      .stream()
      .map(Ref::of)
      .toList();
    try {
      var data = catalog.resolve(active);
      for (var m : rows)
        if (m.get("effective_status").equals("ACTIVE")) {
          Ref r = Ref.of(m);
          var event = data.get(r);
          String reason = hidden.contains(r)
            ? "HIDDEN"
            : event == null || !event.path("eligible").asBoolean()
              ? "INELIGIBLE"
              : null;
          m.put(
            "delivery_status",
            reason == null ? "DELIVERING" : "SUPPRESSED"
          );
          m.put("reason", reason);
        }
    } catch (Failure ex) {
      for (var m : rows)
        if (m.get("effective_status").equals("ACTIVE")) {
          m.put("delivery_status", "SUPPRESSED");
          m.put("reason", "APP_UNAVAILABLE");
        }
    }
  }

  @GetMapping("/{id}")
  Object detail(@PathVariable UUID id) {
    var m = row(id);
    decorate(List.of(m));
    return m;
  }

  @GetMapping
  Object list(
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size,
    @RequestParam(defaultValue = "") String q
  ) {
    var result = d.page(
      "select * from promotions where concat_ws(' ',organization_id,event_id,tier,origin,operational_status,payment_status,notes) ilike ? order by starts_at desc,id",
      page,
      size,
      "%" + q + "%"
    );
    decorate((List<Map<String, Object>>) result.get("content"));
    return result;
  }

  void validate(Campaign c) {
    check(
      c.startsAt() != null &&
        c.endsAt() != null &&
        c.startsAt().isBefore(c.endsAt()) &&
        clock.instant().isBefore(c.endsAt()),
      422,
      "INVALID_RANGE"
    );
    check(
      "MXN".equals(c.currency()) &&
        c.amount() != null &&
        c.amount().scale() <= 2 &&
        c.amount().precision() <= 14 &&
        (("PAID".equals(c.origin()) && c.amount().signum() > 0) ||
          ("EDITORIAL".equals(c.origin()) && c.amount().signum() == 0)),
      422,
      "INVALID_AMOUNT"
    );
    check(
      "PREMIUM".equals(c.tier()) || "FEATURED".equals(c.tier()),
      422,
      "INVALID_TIER"
    );
    check(
      c.position() > 0 &&
        c.position() <=
        d.count(
          "select capacity from landing_sections where key=?",
          c.tier().equals("PREMIUM") ? "HERO" : "FEATURED"
        ),
      422,
      "CAPACITY_EXCEEDED"
    );
  }

  void available(
    UUID id,
    Ref ref,
    String tier,
    int position,
    Timestamp from,
    Timestamp to
  ) {
    var conflicts = d.sql.queryForList(
      "select * from promotions where id<>? and operational_status='ENABLED' and starts_at<? and ends_at>? and ((organization_id=? and event_id=?) or (tier=? and position=?))",
      id,
      to,
      from,
      ref.organizationId(),
      ref.eventId(),
      tier,
      position
    );
    for (var m : conflicts)
      throw new Failure(
        409,
        Ref.of(m).equals(ref) ? "PROMOTION_OVERLAP" : "SLOT_CONFLICT"
      );
  }

  Map<String, Object> mutable(UUID id, long rev) {
    d.lock();
    var old = row(id);
    check(num(old.get("revision")) == rev, 409, "REVISION_CONFLICT");
    check(
      !List.of("FINISHED", "CANCELLED").contains(state(old, clock.instant())),
      409,
      "INVALID_PROMOTION_STATE"
    );
    return old;
  }

  @PostMapping
  Object create(@RequestBody Campaign c) {
    return d.once(
      "campaign",
      c,
      () -> {
        validate(c);
        catalog.event(c.ref(), true);
      },
      () -> {
        d.lock();
        UUID id = UUID.randomUUID();
        var start = Timestamp.from(c.startsAt());
        var end = Timestamp.from(c.endsAt());
        available(id, c.ref(), c.tier(), c.position(), start, end);
        d.sql.update(
          "insert into promotions(id,organization_id,event_id,tier,origin,position,starts_at,ends_at,amount,currency,payment_status,notes) values(?,?,?,?,?,?,?,?,?,?,?,?)",
          id,
          c.organizationId(),
          c.eventId(),
          c.tier(),
          c.origin(),
          c.position(),
          start,
          end,
          c.amount(),
          c.currency(),
          c.origin().equals("PAID") ? "PENDING" : "EXEMPT",
          c.notes()
        );
        d.audit(d.actor(), "promotion.create", id, null, c);
        return Map.of("id", id);
      }
    );
  }

  @PatchMapping("/{id}")
  void edit(@PathVariable UUID id, @RequestBody Campaign c) {
    validate(c);
    catalog.event(c.ref(), true);
    d.tx.executeWithoutResult(t -> {
      var old = mutable(id, c.expectedRevision());
      check(
        Ref.of(old).equals(c.ref()) &&
          c.origin().equals(old.get("origin")) &&
          (!"PAID".equals(old.get("payment_status")) ||
            c.amount().compareTo((BigDecimal) old.get("amount")) == 0),
        409,
        "INVALID_PAYMENT_STATE"
      );
      var start = Timestamp.from(c.startsAt());
      var end = Timestamp.from(c.endsAt());
      if (old.get("operational_status").equals("ENABLED")) available(
        id,
        c.ref(),
        c.tier(),
        c.position(),
        start,
        end
      );
      d.sql.update(
        "update promotions set tier=?,position=?,starts_at=?,ends_at=?,amount=?,notes=?,revision=revision+1 where id=?",
        c.tier(),
        c.position(),
        start,
        end,
        c.amount(),
        c.notes(),
        id
      );
      d.audit(d.actor(), "promotion.edit", id, old, row(id));
    });
  }

  @PostMapping("/{id}/{action:pause|resume|cancel}")
  void transition(
    @PathVariable UUID id,
    @PathVariable String action,
    @RequestBody Transition b
  ) {
    required(b.reason());
    if (action.equals("resume")) catalog.event(Ref.of(row(id)), true);
    d.tx.executeWithoutResult(t -> {
      var old = mutable(id, b.expectedRevision());
      boolean paused = old.get("operational_status").equals("PAUSED");
      check(
        action.equals("cancel") || paused == action.equals("resume"),
        409,
        "INVALID_PROMOTION_STATE"
      );
      if (action.equals("resume")) available(
        id,
        Ref.of(old),
        old.get("tier").toString(),
        (int) old.get("position"),
        (Timestamp) old.get("starts_at"),
        (Timestamp) old.get("ends_at")
      );
      d.sql.update(
        "update promotions set operational_status=?,revision=revision+1 where id=?",
        action.equals("resume")
          ? "ENABLED"
          : action.equals("pause")
            ? "PAUSED"
            : "CANCELLED",
        id
      );
      d.audit(
        d.actor(),
        "promotion." + action,
        id,
        old.get("operational_status"),
        b
      );
    });
  }

  @PutMapping("/{id}/payment")
  void payment(@PathVariable UUID id, @RequestBody Payment p) {
    check(
      "PAID".equals(p.status()) &&
        p.paidAt() != null &&
        !p.paidAt().isAfter(clock.instant()),
      422,
      "INVALID_PAYMENT_STATE"
    );
    required(p.reference());
    catalog.event(Ref.of(row(id)), true);
    d.tx.executeWithoutResult(t -> {
      var old = mutable(id, p.expectedRevision());
      check(
        old.get("payment_status").equals("PENDING"),
        409,
        "INVALID_PAYMENT_STATE"
      );
      d.sql.update(
        "insert into promotion_payment_records(promotion_id,status,reference,paid_at,actor) values(?,'PAID',?,?,?)",
        id,
        p.reference(),
        Timestamp.from(p.paidAt()),
        d.actor()
      );
      d.sql.update(
        "update promotions set payment_status='PAID',revision=revision+1 where id=?",
        id
      );
      d.audit(d.actor(), "promotion.payment", id, "PENDING", "PAID");
    });
  }
}
