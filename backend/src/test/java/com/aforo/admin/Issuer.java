package com.aforo.admin;

import static com.aforo.admin.Db.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

class Issuer {

  static final RSAKey key;
  static final HttpServer server;
  static final String url;

  static {
    try {
      key = new RSAKeyGenerator(2048).keyID("qa").generate();
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      url = "http://127.0.0.1:" + server.getAddress().getPort();
      server.createContext("/", e -> {
        String body = e.getRequestURI().getPath().equals("/keys")
          ? new JWKSet(key.toPublicJWK()).toString()
          : "{\"issuer\":\"" + url + "\",\"jwks_uri\":\"" + url + "/keys\"}";
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        e.getResponseHeaders().add("Content-Type", "application/json");
        e.sendResponseHeaders(200, bytes.length);
        try (var out = e.getResponseBody()) {
          out.write(bytes);
        }
      });
      server.start();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String token(String aud, String scope) throws Exception {
    var jwt = new SignedJWT(
      new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("qa").build(),
      new JWTClaimsSet.Builder()
        .issuer(url)
        .audience(aud)
        .subject("web")
        .expirationTime(Date.from(Instant.now().plusSeconds(120)))
        .claim("scope", scope)
        .build()
    );
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }
}
