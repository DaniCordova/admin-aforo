package com.aforo.admin;

import static com.aforo.admin.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.testcontainers.containers.PostgreSQLContainer;

class ProvisionTest {

  @Test
  void isolatedRolesAndBootstrap() throws Exception {
    try (
      var pg = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName(
        "aforo_platform"
      )
    ) {
      pg.start();
      String runtime = random(),
        migrator = random();
      try (
        var connection = pg.createConnection("");
        var statement = connection.createStatement()
      ) {
        statement.execute(
          "create role aforo_admin_runtime login password '" + runtime + "'"
        );
        statement.execute(
          "create role aforo_admin_migrator login password '" + migrator + "'"
        );
        statement.execute(
          Files.readString(Path.of("../scripts/provision.sql"))
        );
      }
      var props = new String[] {
        "--spring.main.web-application-type=none",
        "--spring.datasource.url=" +
        pg.getJdbcUrl() +
        "&currentSchema=aforoadm",
        "--spring.datasource.username=aforo_admin_runtime",
        "--spring.datasource.password=" + runtime,
        "--spring.flyway.user=aforo_admin_migrator",
        "--spring.flyway.password=" + migrator,
        "--admin.key=" +
        Base64.getEncoder().encodeToString(
          random().substring(0, 32).getBytes()
        ),
        "--admin.mode=stub",
        "--OWNER_EMAIL=owner@example.org",
        "--OWNER_NAME=QA",
        "--spring.mail.host=127.0.0.1",
        "--spring.mail.port=1",
      };
      try (
        var context = new SpringApplicationBuilder(AforoAdminApplication.class)
          .profiles("test", "bootstrap-owner")
          .web(WebApplicationType.NONE)
          .run(props)
      ) {
        var sql = context.getBean(JdbcTemplate.class);
        assertEquals(
          "aforo_admin_runtime",
          sql.queryForObject("select current_user", String.class)
        );
        assertEquals(
          1,
          sql.queryForObject(
            "select count(*) from platform_users where status='INVITED'",
            Integer.class
          )
        );
        assertFalse(
          sql.queryForObject(
            "select has_table_privilege('aforoadm.roles','INSERT')",
            Boolean.class
          )
        );
        assertThrows(Failure.class, () ->
          context.getBean(Identity.class).run(null)
        );
      }
    }
  }
}
