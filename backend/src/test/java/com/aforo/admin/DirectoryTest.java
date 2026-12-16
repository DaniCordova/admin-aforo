package com.aforo.admin;

import static com.aforo.admin.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;
import org.testcontainers.containers.PostgreSQLContainer;

// Contract-only fixture. No dependency on or credentials for the actual APP cluster.
class DirectoryTest {

  @Test
  void centralReservationsAndIsolatedReceipts() throws Exception {
    try (
      var pg = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName(
        "aforo_platform"
      )
    ) {
      pg.start();
      try (
        var platform = pg.createConnection("");
        var p = platform.createStatement()
      ) {
        p.execute(
          "create schema aforoadm;create table public.organizations(id uuid primary key)"
        );
        p.execute(Files.readString(Path.of("../contracts/app/platform.sql")));
        p.execute("create database tenant_a");
        p.execute("create database tenant_b");
        for (String tenant : List.of("tenant_a", "tenant_b")) {
          UUID org = UUID.randomUUID(),
            id = UUID.randomUUID(),
            event = UUID.randomUUID(),
            operation = UUID.randomUUID();
          String url = pg.getJdbcUrl().replace("/aforo_platform", "/" + tenant);
          try (
            var db = DriverManager.getConnection(
              url,
              pg.getUsername(),
              pg.getPassword()
            );
            var t = db.createStatement()
          ) {
            t.execute(
              "create table users(id uuid primary key,email text unique);create table events(id uuid primary key,slug text unique)"
            );
            t.execute(Files.readString(Path.of("../contracts/app/tenant.sql")));
            String email = tenant + "@example.org";
            p.execute("insert into public.organizations values('" + org + "')");
            p.execute(
              "insert into aforoadm.empresas values('" +
                org +
                "','QA','" +
                tenant +
                "','" +
                email +
                "',null,'ACTIVE','" +
                tenant +
                "',now(),now(),null)"
            );
            platform.setAutoCommit(false);
            p.execute(
              "insert into aforoadm.usuarios(id,empresa_id,full_name,email,role,status,created_at,updated_at) values('" +
                id +
                "','" +
                org +
                "','QA','" +
                email +
                "','ADMIN','ACTIVE',now(),now())"
            );
            p.execute(
              "insert into aforoadm.eventos(id,empresa_id,slug,title,event_date,event_timezone,status,currency,updated_at) values('" +
                event +
                "','" +
                org +
                "','" +
                tenant +
                "','QA',now(),'UTC','PUBLISHED','MXN',now())"
            );
            p.execute(
              "insert into aforoadm.operaciones_tenant(operation_id,empresa_id,tipo,entidad_id,version,operacion,clave,huella) values('" +
                operation +
                "','" +
                org +
                "','EVENTO','" +
                event +
                "',1,'CREATE','a','sample'),(gen_random_uuid(),'" +
                org +
                "','USUARIO','" +
                id +
                "',1,'CREATE','b','sample')"
            );
            platform.commit();
            platform.setAutoCommit(true);
            assertFalse(t.executeQuery("select id from events").next());
            db.setAutoCommit(false);
            t.execute(
              "insert into users values('" +
                id +
                "','" +
                email +
                "');insert into events values('" +
                event +
                "','" +
                tenant +
                "')"
            );
            String receipt =
              "insert into recibos_operacion(operation_id,tipo,entidad_id,version,huella) values('" +
              operation +
              "','EVENTO','" +
              event +
              "',1,'sample') on conflict (operation_id) do nothing";
            assertEquals(1, t.executeUpdate(receipt));
            db.commit();
            assertEquals(0, t.executeUpdate(receipt));
            db.commit();
            assertTrue(
              t
                .executeQuery(
                  "select * from users where id='" +
                    id +
                    "' and email='" +
                    email +
                    "'"
                )
                .next()
            );
            assertTrue(
              t
                .executeQuery(
                  "select * from events where id='" +
                    event +
                    "' and slug='" +
                    tenant +
                    "'"
                )
                .next()
            );
            if (tenant.equals("tenant_b")) {
              assertEquals(
                "23505",
                assertThrows(SQLException.class, () ->
                  p.execute(
                    "update aforoadm.eventos set slug='tenant_a' where id='" +
                      event +
                      "'"
                  )
                ).getSQLState()
              );
              assertEquals(
                "23505",
                assertThrows(SQLException.class, () ->
                  p.execute(
                    "update aforoadm.usuarios set email='tenant_a@example.org' where id='" +
                      id +
                      "'"
                  )
                ).getSQLState()
              );
              assertFalse(
                t
                  .executeQuery("select * from events where slug='tenant_a'")
                  .next()
              );
            }
          }
        }
      }
    }
  }
}
