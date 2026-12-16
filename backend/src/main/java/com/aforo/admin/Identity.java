package com.aforo.admin;

import static com.aforo.admin.Db.*;

import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class Identity implements ApplicationRunner {

  final Db d;
  final Clock clock;
  final StringRedisTemplate redis;
  final MailSender mail;
  final Environment env;
  final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
  final org.springframework.security.crypto.password.PasswordEncoder encoder = org.springframework.security.crypto.password.Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
  static final String USERS =
    "select id,email_normalized as email,full_name,role,status,revision from platform_users join user_roles on user_id=id ";

  Identity(
    Db d,
    Clock clock,
    StringRedisTemplate redis,
    MailSender mail,
    Environment env
  ) {
    this.d = d;
    this.clock = clock;
    this.redis = redis;
    this.mail = mail;
    this.env = env;
  }

  public void run(org.springframework.boot.ApplicationArguments args) {
    if (env.matchesProfiles("bootstrap-owner")) {
      check(
        env.getProperty("spring.main.web-application-type", "").equals("none"),
        503,
        "NON_WEB_ONLY"
      );
      d.tx.executeWithoutResult(t -> {
        d.iam();
        check(
          d.count(
              "select count(*) from user_roles where role='PLATFORM_ADMIN'"
            ) ==
            0,
          409,
          "OWNER_EXISTS"
        );
        invite(
          null,
          new Invite(
            env.getRequiredProperty("OWNER_EMAIL"),
            env.getRequiredProperty("OWNER_NAME"),
            "PLATFORM_ADMIN"
          )
        );
      });
    }
  }

  record Invite(String email, String fullName, String role) {}

  record Edit(String fullName, String role, long expectedRevision) {}

  record Login(String email, String password) {}

  record Token(String token, String password) {}

  record Email(String email) {}

  static String email(String s) {
    String e = required(s).toLowerCase(Locale.ROOT);
    check(
      e.matches("[^ @\\s]+@[^ @\\s]+[.][^ @\\s]+") && e.length() <= 320,
      422,
      "INVALID_EMAIL"
    );
    return e;
  }

  void limit(String user) {
    required(user);
    for (String s : List.of(user, d.req().getRemoteAddr())) {
      String k =
        "adm:limit:" + hash(s) + ":" + clock.instant().getEpochSecond() / 300;
      Long n = redis.opsForValue().increment(k);
      if (n == 1) redis.expire(k, Duration.ofMinutes(6));
      check(n <= 30, 429, "RATE_LIMIT");
    }
  }

  String token(UUID id, String purpose, int minutes) {
    String raw = random();
    d.sql.update(
      "update auth_tokens set consumed_at=now() where user_id=? and purpose=? and consumed_at is null",
      id,
      purpose
    );
    d.sql.update(
      "insert into auth_tokens(token_hash,purpose,user_id,expires_at,security_version) select ?,?,id,?,security_version from platform_users where id=?",
      hash(raw),
      purpose,
      java.sql.Timestamp.from(clock.instant().plusSeconds(minutes * 60L)),
      id
    );
    return raw;
  }

  UUID consume(String raw, String purpose) {
    var rows = d.sql.queryForList(
      "update auth_tokens set consumed_at=now() where token_hash=? and purpose=? and consumed_at is null and expires_at>now() returning user_id,security_version",
      hash(required(raw)),
      purpose
    );
    check(!rows.isEmpty(), 401, "INVALID_TOKEN");
    var row = rows.getFirst();
    check(
      !d.sql
        .queryForList(
          "select id from platform_users where id=? and security_version=? and status=? for update",
          row.get("user_id"),
          row.get("security_version"),
          "invite".equals(purpose) ? "INVITED" : "ACTIVE"
        )
        .isEmpty(),
      401,
      "INVALID_TOKEN"
    );
    return uuid(row.get("user_id"));
  }

  void send(UUID id, String address, boolean activation) {
    String value = token(
      id,
      activation ? "invite" : "reset",
      activation ? 1440 : 30
    );
    var msg = new SimpleMailMessage();
    msg.setFrom(env.getProperty("admin.from"));
    msg.setTo(address);
    msg.setSubject("Acceso a Aforo Admin");
    msg.setText(
      env.getProperty("admin.url") +
        (activation ? "/activate" : "/reset") +
        "#" +
        value
    );
    TransactionSynchronizationManager.registerSynchronization(
      new TransactionSynchronization() {
        public void afterCommit() {
          try {
            mail.send(msg);
          } catch (MailException ex) {
            org.slf4j.LoggerFactory.getLogger(Identity.class).error(
              "MAIL_FAILED user={}",
              id
            );
          }
        }
      }
    );
  }

  Object invite(UUID actor, Invite i) {
    String e = email(i.email);
    UUID id = UUID.randomUUID();
    d.sql.update(
      "insert into platform_users(id,email_normalized,full_name,status) values(?,?,?,'INVITED')",
      id,
      e,
      required(i.fullName)
    );
    d.sql.update("insert into user_roles values(?,?)", id, required(i.role));
    send(id, e, true);
    d.audit(actor, "iam.invite", id, null, i.role);
    return Map.of("id", id);
  }

  @GetMapping("/auth/csrf")
  Object csrf(CsrfToken c) {
    return Map.of("token", c.getToken(), "header", c.getHeaderName());
  }

  @PostMapping("/auth/login")
  Object login(@RequestBody Login l) {
    String e = email(l.email);
    limit(e);
    check(l.password!=null&&!l.password.isBlank()&&l.password.length()<=200,401,"INVALID_LOGIN");
    return authenticate("iam.login", () -> {
      var users = d.sql.queryForList(
        "select id,password_hash from platform_users where email_normalized=? and status='ACTIVE' for update",
        e
      );
      check(!users.isEmpty(),401,"INVALID_LOGIN");
      String stored=(String)users.getFirst().get("password_hash");
      boolean valid=stored!=null && (stored.startsWith("{pbkdf2}")
        ? encoder.matches(l.password,stored.substring(8))
        : l.password.getBytes(StandardCharsets.UTF_8).length<=72 && bcrypt.matches(l.password,stored));
      check(valid,401,"INVALID_LOGIN");
      return uuid(users.getFirst().get("id"));
    });
  }

  void password(UUID id, String p) {
    check(
      p!=null && p.length()>=8 && p.length()<=200 &&
      p.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9])(?=.*[^A-Za-z0-9]).+$"),
      422,
      "INVALID_PASSWORD"
    );
    d.sql.update(
      "update platform_users set password_hash=? where id=?",
      "{pbkdf2}"+encoder.encode(p),
      id
    );
    revoke(id);
  }

  @PostMapping("/auth/activate")
  Object activate(@RequestBody Token a) {
    limit(a.token);
    return authenticate("iam.activate", () -> {
      UUID id = consume(a.token, "invite");
      password(id, a.password);
      d.sql.update("update platform_users set status='ACTIVE',revision=revision+1 where id=?",id);
      return id;
    });
  }

  @PostMapping("/auth/recovery/request")
  void request(@RequestBody Email a) {
    String e = email(a.email);
    limit(e);
    d.tx.executeWithoutResult(t ->
      d.sql
        .queryForList(
          "select id,status from platform_users where email_normalized=? and status<>'DISABLED' for update",
          e
        )
        .forEach(u -> {
          UUID id = uuid(u.get("id"));
          boolean pending = u.get("status").equals("INVITED");
          if (pending) revoke(id);
          send(id, e, pending);
          d.audit(id, pending ? "iam.resend" : "iam.recovery", id, null, null);
        })
    );
  }

  @PostMapping("/auth/recovery/confirm")
  void reset(@RequestBody Token a) {
    limit(a.token);
    d.tx.executeWithoutResult(t -> {
      UUID id = consume(a.token, "reset");
      password(id, a.password);
      d.audit(id, "iam.reset", id, null, null);
    });
  }

  private Object authenticate(String action,java.util.function.Supplier<UUID> verify){
    HttpServletRequest req=d.req();
    UUID id=d.tx.execute(t->{
      UUID user=verify.get();
      d.audit(user,action,user,null,null);
      req.setAttribute(
        "version",
        d.count("select security_version from platform_users where id=?", user)
      );
      return user;
    });
    req.getSession().invalidate();
    var session = req.getSession(true);
    session.setAttribute("uid", id);
    session.setAttribute("sv", req.getAttribute("version"));
    session.setAttribute("until", clock.millis() + 43200000L);
    session.setAttribute(
      org.springframework.session.FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
      id.toString()
    );
    return user(id);
  }

  @GetMapping("/auth/me")
  Object me() {
    var u = user(d.actor());
    u.put("permissions", d.req().getAttribute("permissions"));
    u.put("mode", env.getProperty("admin.mode"));
    return u;
  }

  @PostMapping("/auth/logout")
  void logout() {
    d.audit(d.actor(), "iam.logout", d.actor(), null, null);
    d.req().getSession().invalidate();
  }

  void revoke(UUID id) {
    d.sql.update(
      "update platform_users set security_version=security_version+1 where id=?",
      id
    );
    d.sql.update(
      "delete from spring_session where principal_name=?",
      id.toString()
    );
  }

  @GetMapping("/users/{id}")
  Map<String, Object> user(@PathVariable UUID id) {
    return d.one(USERS + "where id=?", id);
  }

  @GetMapping("/users")
  Object users(
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size,
    @RequestParam(defaultValue = "") String q,
    @RequestParam(defaultValue = "") String role,
    @RequestParam(defaultValue = "") String status
  ) {
    return d.page(
      USERS +
        "where concat(full_name,email_normalized) ilike ? and role like ? and status like ? order by email_normalized",
      page,
      size,
      "%" + q + "%",
      role.isEmpty() ? "%" : role,
      status.isEmpty() ? "%" : status
    );
  }

  @PostMapping("/users")
  Object add(@RequestBody Invite i) {
    return d.once("invite", i, () -> invite(d.actor(), i));
  }

  @PatchMapping("/users/{id}")
  void edit(@PathVariable UUID id, @RequestBody Edit e) {
    change(id, "edit", e);
  }

  @PostMapping("/users/{id}/{action:deactivate|reactivate|revoke-sessions}")
  void change(
    @PathVariable UUID id,
    @PathVariable String action,
    @RequestBody Edit e
  ) {
    d.tx.executeWithoutResult(t -> {
      d.iam();
      var u = user(id);
      check(
        num(u.get("revision")) == e.expectedRevision,
        409,
        "REVISION_CONFLICT"
      );
      String status = u.get("status").toString(),
        role = u.get("role").toString(),
        name = u.get("full_name").toString();
      switch (action) {
        case "edit" -> {
          role = required(e.role);
          name = required(e.fullName);
        }
        case "deactivate" -> status = "DISABLED";
        case "reactivate" -> {
          check(status.equals("DISABLED"), 409, "INVALID_STATE");
          status = d.count(
              "select count(*) from platform_users where id=? and password_hash is not null",
              id
            ) >
            0
            ? "ACTIVE"
            : "INVITED";
        }
      }
      d.sql.update(
        "update platform_users set status=?,full_name=?,revision=revision+1 where id=?",
        status,
        name,
        id
      );
      d.sql.update("update user_roles set role=? where user_id=?", role, id);
      check(
        d.count(
            "select count(*) from platform_users join user_roles on id=user_id where status='ACTIVE' and role='PLATFORM_ADMIN'"
          ) >
          0,
        409,
        "LAST_PLATFORM_ADMIN"
      );
      revoke(id);
      d.audit(
        d.actor(),
        "iam." + action,
        id,
        List.of(u.get("role"), u.get("status")),
        List.of(role, status)
      );
    });
  }

  @GetMapping("/audit-logs")
  Object logs(
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "20") int size,
    @RequestParam(defaultValue = "") String q,
    @RequestParam(defaultValue = "1970-01-01T00:00:00Z") Instant from,
    @RequestParam(defaultValue = "9999-01-01T00:00:00Z") Instant to
  ) {
    return d.page(
      "select id,actor_id,action,entity_type,entity_id,before_json::text,after_json::text,request_id,created_at from platform_audit_logs where concat_ws(' ',actor_id,action,entity_id,request_id) ilike ? and created_at between ? and ? order by id desc",
      page,
      size,
      "%" + q + "%",
      java.sql.Timestamp.from(from),
      java.sql.Timestamp.from(to)
    );
  }
}
