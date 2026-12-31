package io.cloudscale.control;

import java.security.*;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static java.nio.charset.StandardCharsets.UTF_8;

@Component
class Access {
    final JdbcTemplate db;
    final HttpServletRequest request;
    private static final SecureRandom RANDOM = new SecureRandom();

    Access(JdbcTemplate db, HttpServletRequest request) {
        this.db = db;
        this.request = request;
    }

    record User(String email, String name, String org, String tenant, String role, String scope) {
        boolean allows(String namespace) { return scope.equals("*") || scope.equals(namespace); }
        void require(String... roles) {
            if (!role.equals("ADMIN") && !List.of(roles).contains(role)) throw denied();
        }
    }

    static String token() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    static long now() { return Instant.now().toEpochMilli(); }
    static String id() { return UUID.randomUUID().toString(); }
    static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    static ResponseStatusException invalid(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
    static ResponseStatusException unauthorized() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED); }

    @org.springframework.beans.factory.annotation.Value("${spring.datasource.url}")
    private String url;

    void bind(String tenant) {
        if(url.startsWith("jdbc:postgresql:") &&
                org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            db.queryForObject("SELECT set_config('cloudscale.tenant',?,true)",String.class,tenant);
    }

    User user() {
        String auth = request.getHeader("Authorization");
        boolean machine = auth != null && auth.startsWith("Bearer ");
        var session = request.getSession(false);
        String email = session == null ? null : (String)session.getAttribute("email");
        if (!machine && email == null) throw unauthorized();
        String query = """
            SELECT m.email,m.name,o.name,m.tenant,m.role,m.scope FROM member m
            JOIN organization o ON o.id=m.tenant WHERE m.email=?
            """;
        if (machine) {
            if (!request.getMethod().equals("GET")) throw denied();
            query = """
                SELECT m.email,m.name,o.name,m.tenant,'VIEWER',k.scope FROM member m
                JOIN organization o ON o.id=m.tenant JOIN api_key k ON k.email=m.email
                WHERE k.digest=? AND k.expires>? AND (m.scope='*' OR m.scope=k.scope)
                """;
        }
        var user=db.query(query, (rs,i) -> new User(rs.getString(1),rs.getString(2),rs.getString(3),
            rs.getString(4),rs.getString(5),rs.getString(6)),
            machine ? new Object[]{digest(auth.substring(7)),now()} : new Object[]{email})
            .stream().findFirst().orElseThrow(Access::unauthorized);
        bind(user.tenant());
        return user;
    }

    void audit(User user, String action, String detail) {
        audit(user.tenant(), user.email(), action, detail);
    }

    void audit(String tenant, String actor, String action, String detail) {
        db.update("INSERT INTO audit(tenant,occurred,actor,action,detail) VALUES(?,?,?,?,?)",
            tenant,now(),actor,action,detail);
    }
}
