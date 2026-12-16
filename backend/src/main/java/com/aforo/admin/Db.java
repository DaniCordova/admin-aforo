package com.aforo.admin;

import static com.aforo.admin.Db.*;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@Component
class Db {

  final JdbcTemplate sql;
  final TransactionTemplate tx;
  final ObjectMapper json;
  final org.springframework.beans.factory.ObjectProvider<
    HttpServletRequest
  > request;

  HttpServletRequest req() {
    return request.getObject();
  }

  Db(
    JdbcTemplate sql,
    TransactionTemplate tx,
    ObjectMapper json,
    org.springframework.beans.factory.ObjectProvider<HttpServletRequest> req
  ) {
    this.sql = sql;
    this.tx = tx;
    this.json = json;
    this.request = req;
  }

  static class Failure extends RuntimeException {

    final int status;

    Failure(int status, String code) {
      super(code);
      this.status = status;
    }
  }

  static void check(boolean ok, int status, String code) {
    if (!ok) throw new Failure(status, code);
  }

  static String required(String s) {
    check(
      s != null && !s.isBlank() && s.length() <= 1000,
      422,
      "INVALID_INPUT"
    );
    return s.trim();
  }

  static String hash(String s) {
    try {
      return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(
          s.getBytes(StandardCharsets.UTF_8)
        )
      );
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static UUID uuid(Object v) {
    return UUID.fromString(v.toString());
  }

  static long num(Object v) {
    return ((Number) v).longValue();
  }

  static String random() {
    byte[] b = new byte[32];
    new SecureRandom().nextBytes(b);
    return HexFormat.of().formatHex(b);
  }

  String encode(Object o) {
    try {
      return json.writeValueAsString(o);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  JsonNode parse(Object o) {
    try {
      return json.readTree(o.toString());
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  Map<String, Object> one(String q, Object... args) {
    var rows = sql.queryForList(q, args);
    check(!rows.isEmpty(), 404, "NOT_FOUND");
    return rows.getFirst();
  }

  long count(String q, Object... args) {
    return sql.queryForObject(q, Long.class, args);
  }

  UUID actor() {
    return (UUID) req().getAttribute("uid");
  }

  void audit(
    UUID actor,
    String action,
    Object id,
    Object before,
    Object after
  ) {
    sql.update(
      "insert into platform_audit_logs(actor_id,action,entity_type,entity_id,before_json,after_json,request_id) values(?,?,?,?,?::jsonb,?::jsonb,?)",
      actor,
      action,
      action.split("[.]")[0],
      String.valueOf(id),
      encode(before),
      encode(after),
      org.slf4j.MDC.get("rid") == null ? "bootstrap" : org.slf4j.MDC.get("rid")
    );
  }

  void lock() {
    sql.update("update landing_state set epoch=epoch+1 where id=1");
  }

  void iam() {
    sql.queryForList("select pg_advisory_xact_lock(584001)");
  }

  JsonNode once(String op, Object body, Supplier<Object> work) {
    return once(op, body, () -> {}, work);
  }

  JsonNode once(
    String op,
    Object body,
    Runnable validate,
    Supplier<Object> work
  ) {
    String key = required(req().getHeader("Idempotency-Key"));
    String digest = hash(encode(body));
    var cached = sql.queryForList(
      "select request_hash,result from idempotency_records where actor=? and operation=? and key=?",
      actor(),
      op,
      key
    );
    if (!cached.isEmpty()) {
      check(
        cached.getFirst().get("request_hash").equals(digest),
        409,
        "KEY_CONFLICT"
      );
      return parse(cached.getFirst().get("result"));
    }
    validate.run();
    return tx.execute(t -> {
      sql.queryForList(
        "select pg_advisory_xact_lock(hashtextextended(?,1))",
        actor() + op + key
      );
      var prior = sql.queryForList(
        "select request_hash,result from idempotency_records where actor=? and operation=? and key=?",
        actor(),
        op,
        key
      );
      if (!prior.isEmpty()) {
        check(
          prior.getFirst().get("request_hash").equals(digest),
          409,
          "KEY_CONFLICT"
        );
        return parse(prior.getFirst().get("result"));
      }
      String result = encode(work.get());
      sql.update(
        "insert into idempotency_records values(?,?,?,?,?::jsonb,now()+interval '1 day')",
        actor(),
        op,
        key,
        digest,
        result
      );
      return parse(result);
    });
  }

  Map<String, Object> page(String query, int page, int size, Object... args) {
    check(
      page >= 0 && page <= 1000000 && size > 0 && size <= 100,
      422,
      "INVALID_PAGE"
    );
    long total = count("select count(*) from (" + query + ") paged", args);
    return Map.of(
      "page",
      page,
      "size",
      size,
      "total_elements",
      total,
      "total_pages",
      (total + size - 1) / size,
      "content",
      sql.queryForList(
        query + " limit " + size + " offset " + page * size,
        args
      )
    );
  }
}

@RestControllerAdvice
class Errors {

  @ExceptionHandler(Exception.class)
  org.springframework.http.ResponseEntity<?> handle(Exception ex) {
    int status = ex instanceof Failure f
      ? f.status
      : ex instanceof org.springframework.dao.DataIntegrityViolationException
        ? 409
        : ex instanceof org.springframework.dao.DataAccessException
          ? 503
          : ex instanceof org.springframework.web.ErrorResponse err
            ? err.getStatusCode().value()
            : ex instanceof IllegalArgumentException ||
              ex instanceof
                org.springframework.http.converter.HttpMessageNotReadableException
              ? 422
              : 500;
    String code = ex instanceof Failure ? ex.getMessage() : "HTTP_" + status;
    return org.springframework.http.ResponseEntity.status(status).body(
      Map.of(
        "code",
        code,
        "message",
        "No se completó la operación",
        "request_id",
        String.valueOf(org.slf4j.MDC.get("rid")),
        "field_errors",
        List.of()
      )
    );
  }
}
