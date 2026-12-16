package com.aforo.admin;

import static com.aforo.admin.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.web.bind.annotation.*;

class RulesTest {

  @Test
  void intervalAndPrecedence() {
    var now = Instant.parse("2027-01-01T00:00:00Z");
    var m = new HashMap<String, Object>();
    m.put("starts_at", Timestamp.from(now));
    m.put("ends_at", Timestamp.from(now.plusSeconds(30)));
    m.put("operational_status", "ENABLED");
    m.put("payment_status", "PENDING");
    assertEquals("SCHEDULED", Promotions.state(m, now.minusNanos(1)));
    assertEquals("PENDING_PAYMENT", Promotions.state(m, now));
    m.put("payment_status", "PAID");
    assertEquals("ACTIVE", Promotions.state(m, now));
    assertEquals("FINISHED", Promotions.state(m, now.plusSeconds(30)));
    m.put("operational_status", "PAUSED");
    assertEquals("PAUSED", Promotions.state(m, now));
    m.put("operational_status", "CANCELLED");
    assertEquals("CANCELLED", Promotions.state(m, now.plusSeconds(40)));
  }
}
