package com.aforo.admin;

import static com.aforo.admin.Db.*;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.*;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
class Security {

  @Bean
  @Order(1)
  SecurityFilterChain service(HttpSecurity h, Environment env)
    throws Exception {
    h
      .securityMatcher("/api/v1/internal/**")
      .csrf(c -> c.disable())
      .sessionManagement(s ->
        s.sessionCreationPolicy(
          org.springframework.security.config.http.SessionCreationPolicy.STATELESS
        )
      );
    String issuer = env.getProperty("AFORO_ADMIN_SERVICE_ISSUER", "");
    if (issuer.isBlank()) {
      check(
        env.matchesProfiles("local | test") && !env.matchesProfiles("prod"),
        503,
        "SERVICE_ISSUER_REQUIRED"
      );
      return h.authorizeHttpRequests(a -> a.anyRequest().denyAll()).build();
    }
    String aud = required(
      env.getRequiredProperty("AFORO_ADMIN_SERVICE_AUDIENCE")
    );
    var decoder = NimbusJwtDecoder.withIssuerLocation(issuer).build();
    decoder.setJwtValidator(
      new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(issuer),
        new JwtClaimValidator<List<String>>(
          "aud",
          a -> a != null && a.contains(aud)
        ),
        new JwtClaimValidator<Instant>("exp", Objects::nonNull)
      )
    );
    return h
      .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder)))
      .authorizeHttpRequests(a ->
        a
          .requestMatchers("/api/v1/internal/landing/composition")
          .hasAuthority("SCOPE_landing.read")
          .anyRequest()
          .denyAll()
      )
      .build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain human(HttpSecurity h, Db db, Clock clock)
    throws Exception {
    return h
      .requestCache(c -> c.disable())
      .exceptionHandling(e ->
        e
          .authenticationEntryPoint((q, r, x) -> fail(r, 401))
          .accessDeniedHandler((q, r, x) -> fail(r, 403))
      )
      .addFilterBefore(
        new OncePerRequestFilter() {
          protected void doFilterInternal(
            HttpServletRequest q,
            HttpServletResponse r,
            FilterChain chain
          ) throws IOException, ServletException {
            var s = q.getSession(false);
            if (s != null && s.getAttribute("uid") instanceof UUID id) {
              if (
                (long) s.getAttribute("until") <= clock.millis() ||
                db.count(
                  "select count(*) from platform_users where id=? and status='ACTIVE' and security_version=?",
                  id,
                  s.getAttribute("sv")
                ) !=
                1
              ) s.invalidate();
              else {
                var perms = db.sql.queryForList(
                  "select permission from user_roles join role_permissions using(role) where user_id=?",
                  String.class,
                  id
                );
                q.setAttribute("uid", id);
                q.setAttribute("permissions", perms);
                SecurityContextHolder.getContext().setAuthentication(
                  new UsernamePasswordAuthenticationToken(
                    id,
                    null,
                    perms.stream().map(SimpleGrantedAuthority::new).toList()
                  )
                );
              }
            }
            chain.doFilter(q, r);
          }
        },
        AnonymousAuthenticationFilter.class
      )
      .authorizeHttpRequests(a -> {
        String p = "/api/v1/";
        a
          .requestMatchers(
            "/actuator/health",
            "/actuator/health/**",
            p + "auth/csrf",
            p + "auth/login",
            p + "auth/recovery/**",
            p + "auth/activate"
          )
          .permitAll()
          .requestMatchers(p + "auth/me", p + "auth/logout")
          .authenticated()
          .requestMatchers("/v3/api-docs/**")
          .hasAuthority("iam:read")
          .requestMatchers(p + "promotions/*/payment")
          .hasAuthority("promotions:payment_write")
          .requestMatchers(p + "events/*/*/visibility", p + "landing/publish")
          .hasAuthority("landing:publish")
          .requestMatchers(p + "landing/preview")
          .hasAuthority("landing:read");
        Map.of(
          "events",
          "catalog",
          "organizations",
          "catalog",
          "dashboard",
          "dashboard",
          "audit-logs",
          "audit",
          "users",
          "iam",
          "landing",
          "landing",
          "promotions",
          "promotions"
        ).forEach((path, role) -> {
          a
            .requestMatchers(
              org.springframework.http.HttpMethod.GET,
              p + path + "/**"
            )
            .hasAuthority(role + ":read");
          if (List.of("users", "landing", "promotions").contains(path)) a
            .requestMatchers(p + path + "/**")
            .hasAuthority(role + ":write");
        });
        a.anyRequest().denyAll();
      })
      .build();
  }

  static void fail(HttpServletResponse r, int status) throws IOException {
    r.setStatus(status);
    r.setContentType("application/json");
    r
      .getWriter()
      .write(
        "{\"code\":\"HTTP_" +
          status +
          "\",\"message\":\"Acceso denegado\",\"field_errors\":[],\"request_id\":\"" +
          MDC.get("rid") +
          "\"}"
      );
  }
}

@org.springframework.stereotype.Component
@Order(Integer.MIN_VALUE + 10)
class Trace extends OncePerRequestFilter {

  protected void doFilterInternal(
    HttpServletRequest q,
    HttpServletResponse r,
    FilterChain chain
  ) throws IOException, ServletException {
    String rid = UUID.randomUUID().toString();
    r.setHeader("X-Request-Id", rid);
    try (var ctx = MDC.putCloseable("rid", rid)) {
      chain.doFilter(q, r);
    }
  }
}
