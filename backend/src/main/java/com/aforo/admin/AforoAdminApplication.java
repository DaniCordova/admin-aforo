package com.aforo.admin;

import static com.aforo.admin.Db.*;

import java.time.*;
import java.util.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
public class AforoAdminApplication {

  public static void main(String[] args) {
    var context = SpringApplication.run(AforoAdminApplication.class, args);
    if (
      context.getEnvironment().matchesProfiles("bootstrap-owner")
    ) context.close();
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
