package io.cloudscale.control;

import java.time.Instant;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static io.cloudscale.control.Access.*;

@Configuration
@Profile("api")
class BrowserSecurity {
    @Bean org.springframework.security.core.userdetails.UserDetailsService disableDefaultLogin() {
        return name -> { throw new org.springframework.security.core.userdetails.UsernameNotFoundException("Use the session API"); };
    }
    @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
        // API authorization is evaluated against current DB membership on every request.
        return http.csrf(c -> c.ignoringRequestMatchers("/api/v1/agent/**"))
            .authorizeHttpRequests(c -> c.requestMatchers("/api/v1/**","/actuator/health","/v3/api-docs/**","/error")
                .permitAll().anyRequest().denyAll()).build();
    }
}

@RestController
@RequestMapping("/api/v1")
@Transactional
class Identity {
    private final Access access;
    private final Argon2PasswordEncoder encoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    Identity(Access access) { this.access = access; }

    @GetMapping("/csrf") Map<String,String> csrf(CsrfToken token) { return Map.of("token",token.getToken()); }
    @GetMapping("/auth/me") User me() { return access.user(); }

    record Credentials(@NotBlank @Email @Size(max=254) String email,
                       @NotBlank @Size(min=12,max=128) String password,
                       @Size(max=100) String name, @Size(max=120) String org, String invitation) {
        String normalized() { return email.toLowerCase(Locale.ROOT); }
    }

    @PostMapping("/auth/signup")
    User signup(@Valid @RequestBody Credentials c) {
        if (c.name()==null || c.name().isBlank()) throw invalid("Enter your name");
        String tenant = id(), role = "ADMIN", scope = "*";
        if (c.invitation()!=null && !c.invitation().isBlank()) {
            String hash = digest(c.invitation());
            var row = access.db.queryForList("SELECT * FROM invitation WHERE digest=? AND email=? AND expires>? FOR UPDATE",
                hash,c.normalized(),now()).stream().findFirst().orElseThrow(Access::denied);
            tenant=(String)row.get("tenant");
            role=(String)row.get("role");
            scope=(String)row.get("scope");
            access.db.update("DELETE FROM invitation WHERE digest=?",hash);
        } else {
            if (c.org()==null || c.org().isBlank()) throw invalid("Enter your organisation");
            access.db.update("INSERT INTO organization(id,name) VALUES(?,?)",tenant,c.org());
        }
        try {
            access.db.update("INSERT INTO member(email,tenant,name,password_hash,role,scope) VALUES(?,?,?,?,?,?)",
                c.normalized(),tenant,c.name(),encoder.encode(c.password()),role,scope);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Account already exists");
        }
        return session(c.normalized(),"signup");
    }

    @PostMapping("/auth/login")
    User login(@Valid @RequestBody Credentials c) {
        var hash = access.db.queryForList("SELECT password_hash FROM member WHERE email=?",String.class,c.normalized());
        if (hash.isEmpty() || !encoder.matches(c.password(),hash.getFirst())) throw unauthorized();
        return session(c.normalized(),"login");
    }

    private User session(String email,String event) {
        access.request.getSession().invalidate();
        access.request.getSession().setAttribute("email",email);
        var u=me();
        access.audit(u,event,email);
        return u;
    }

    @PostMapping("/auth/logout")
    void logout() {
        var u=me();
        access.audit(u,"logout",u.email());
        access.request.getSession().invalidate();
    }

    @GetMapping("/members")
    List<Map<String,Object>> members() {
        var u=me(); u.require("AUDITOR");
        return access.db.queryForList("SELECT name,email,role,scope,team FROM member WHERE tenant=? ORDER BY email",u.tenant());
    }

    record Invite(@Email @NotBlank @Size(max=254) String email,
                  @NotNull @Pattern(regexp="ADMIN|SRE|FINOPS|VIEWER|DEVELOPER|AUDITOR") String role,
                  @NotNull @Pattern(regexp="[*]|[a-z0-9-]{1,63}") String scope) {}

    @PostMapping("/invitations")
    Map<String,String> invite(@Valid @RequestBody Invite invite) {
        var u=me(); u.require();
        if (!invite.scope().equals("*") && !List.of("VIEWER","DEVELOPER","SRE").contains(invite.role()))
            throw invalid("Organisation roles require wildcard scope");
        String raw=token();
        access.db.update("INSERT INTO invitation VALUES (?,?,?,?,?,?)",digest(raw),u.tenant(),
            invite.email().toLowerCase(Locale.ROOT),invite.role(),invite.scope(),now()+86400000);
        access.audit(u,"invite",invite.email()+" "+invite.role()+" "+invite.scope());
        return Map.of("token",raw);
    }

    record Scope(@NotNull @Pattern(regexp="[*]|[a-z0-9-]{1,63}") String scope) {}

    @PostMapping("/keys")
    Map<String,String> rotate(@Valid @RequestBody Scope key) {
        var u=me(); u.require();
        String raw=token();
        access.db.update("DELETE FROM api_key WHERE email=? AND scope=?",u.email(),key.scope());
        access.db.update("INSERT INTO api_key VALUES (?,?,?,?)",digest(raw),u.email(),key.scope(),now()+2592000000L);
        access.audit(u,"rotate read key",key.scope());
        return Map.of("token",raw);
    }

    @GetMapping("/audit-logs")
    List<Map<String,Object>> audit(@RequestParam(defaultValue="") String q) {
        var u=me(); u.require("AUDITOR","SRE");
        if(!u.scope().equals("*")) throw denied();
        return access.db.query("""
            SELECT occurred,actor,action,detail FROM audit WHERE tenant=?
            AND lower(actor || action || detail) LIKE ? ORDER BY id DESC LIMIT 500
            """,(rs,i)->Map.of("at",Instant.ofEpochMilli(rs.getLong(1)),"actor",rs.getString(2),
                "action",rs.getString(3),"detail",rs.getString(4)),u.tenant(),"%"+q.toLowerCase(Locale.ROOT)+"%");
    }
}
