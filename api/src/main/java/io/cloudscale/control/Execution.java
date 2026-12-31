package io.cloudscale.control;

import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static io.cloudscale.control.Access.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Execution {
    private final Policies policies;
    private final JdbcTemplate db;
    private final Access access;
    private final PrivateKey key;
    private final boolean fourEyes;

    Execution(Policies policies, Access access,@Value("${CLOUDSCALE_SIGNING_KEY:}") String encoded,
              @Value("${FOUR_EYES:true}") boolean fourEyes) throws GeneralSecurityException {
        this.policies=policies;
        this.db=access.db;
        this.access=access;
        this.fourEyes=fourEyes;
        key=encoded.isBlank()?null:KeyFactory.getInstance("Ed25519").generatePrivate(
            new PKCS8EncodedKeySpec(Base64.getDecoder().decode(encoded)));
    }

    record Freeze(@NotNull Boolean frozen) {}
    @GetMapping("/scaling/freeze")
    Freeze state() { return new Freeze(policies.frozen(access.user().tenant())); }

    @PostMapping("/scaling/freeze")
    Freeze freeze(@Valid @RequestBody Freeze input) {
        var u=access.user(); u.require("SRE");
        if(!u.scope().equals("*")) throw denied();
        policies.lock(u.tenant());
        db.update("UPDATE organization SET frozen=? WHERE id=?",input.frozen(),u.tenant());
        if(input.frozen()) db.update("""
            UPDATE recommendation SET status='CANCELLED' WHERE status IN ('QUEUED','PENDING') AND workload_id IN
            (SELECT w.id FROM workload w JOIN cluster c ON w.cluster_id=c.id WHERE c.tenant=?)
            """,u.tenant());
        access.audit(u,"freeze",input.frozen().toString());
        return input;
    }

    @PostMapping("/recommendations/{id}/{action:approve|reject}")
    Map<String,String> decide(@PathVariable String id,@PathVariable String action,
                  @RequestHeader("Idempotency-Key") String idem) {
        if(idem.isBlank() || idem.length()>128) throw invalid("Invalid idempotency key");
        var u=access.user(); u.require("SRE");
        policies.lock(u.tenant());
        var row=db.queryForList("SELECT * FROM recommendation WHERE id=?",id)
            .stream().findFirst().orElseThrow(Access::missing);
        var w=policies.scope(u,(String)row.get("workload_id"));
        if(idem.equals(row.get("idem"))) return Map.of("status",(String)row.get("status"));
        if(!"PENDING".equals(row.get("status"))) throw invalid("No longer pending");
        if(action.equals("reject")) {
            db.update("UPDATE recommendation SET status='REJECTED',idem=? WHERE id=?",idem,id);
            access.audit(u,"reject",id);
            return Map.of("status","REJECTED");
        }
        boolean demo=(boolean)w.get("demo");
        if(!demo && fourEyes && u.email().equals(row.get("requester"))) throw denied();
        if(!demo && key==null) throw invalid("Cluster writes disabled: signing key unavailable");
        if(!valid(u.tenant(),w,row) || db.queryForObject("""
            SELECT count(*) FROM recommendation WHERE workload_id=? AND
            ((status='QUEUED' AND expires>?) OR status IN ('SENT','APPLIED','VERIFIED','FAILED'))
            """,Integer.class,w.get("id"),now())!=0) throw invalid("Expired, blocked or no longer safe");
        String status=demo?"SIMULATED":"QUEUED";
        db.update("UPDATE recommendation SET status=?,idem=?,approved=?,lease_until=? WHERE id=?",
            status,idem,now(),now()/1000+900,id);
        access.audit(u,"approve",id+" "+status);
        return Map.of("status",status);
    }

    private boolean valid(String tenant,Map<String,Object> w,Map<String,Object> row) {
        if((long)row.get("expires")<=now() || !Objects.equals(w.get("hpa_min"),row.get("baseline"))) return false;
        var d=policies.evaluate(tenant,w);
        return d.approvable() && d.desired()==(int)row.get("desired");
    }

    record Command(String id,String namespace,String name,String kind,int baseline,int desired,
                   long expiresAt,long leaseUntil,String signature) {}

    List<Command> dispatch(Inventory.Agent agent) {
        if(key==null) return List.of();
        policies.lock(agent.tenant());
        if(policies.frozen(agent.tenant())) return List.of();
        var commands=new ArrayList<Command>();
        for(var row:db.queryForList("""
            SELECT r.*,w.name,w.kind,w.namespace FROM recommendation r JOIN workload w ON w.id=r.workload_id
            WHERE w.cluster_id=? AND w.active AND r.status='QUEUED' AND r.expires>?
            """,agent.id(),now())) {
            String id=(String)row.get("id");
            var principal=new User(agent.id(),"","",agent.tenant(),"AGENT","*");
            var w=policies.scope(principal,(String)row.get("workload_id"));
            if(!valid(agent.tenant(),w,row)) {
                db.update("UPDATE recommendation SET status='CANCELLED' WHERE id=?",id);
                access.audit(principal,"cancel",id);
                continue;
            }
            String namespace=(String)w.get("namespace"),name=(String)w.get("name"),kind=(String)w.get("kind");
            int base=(int)row.get("baseline"),desired=(int)row.get("desired");
            long expiry=(long)row.get("expires")/1000,lease=(long)row.get("lease_until");
            String data=String.join("\n",agent.id(),id,namespace,name,kind,""+base,""+desired,""+expiry,""+lease);
            commands.add(new Command(id,namespace,name,kind,base,desired,expiry,lease,sign(data)));
            db.update("UPDATE recommendation SET status='SENT' WHERE id=?",id);
            access.audit(principal,"dispatch",id+" "+base+" -> "+desired);
        }
        return commands;
    }

    private String sign(String data) {
        try {
            var signer=Signature.getInstance("Ed25519");
            signer.initSign(key);
            signer.update(data.getBytes(UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    record Result(@NotBlank String id,@NotNull @Pattern(regexp="APPLIED|VERIFIED|FAILED|RESTORED|REJECTED") String status,
                  @NotNull @Size(max=500) String detail) {}
    @PostMapping("/agent/result")
    Map<String,Boolean> result(@RequestHeader("Authorization") String auth,@Valid @RequestBody Result result) {
        var agent=policies.resolve(auth);
        var current=db.queryForList("""
            SELECT r.status FROM recommendation r JOIN workload w ON w.id=r.workload_id WHERE r.id=? AND w.cluster_id=?
            """,String.class,result.id(),agent.id()).stream().findFirst().orElseThrow(Access::missing);
        if(!current.equals(result.status()) && Set.of("SENT","APPLIED","VERIFIED","FAILED").contains(current)) {
            if(current.equals("FAILED") && !result.status().equals("RESTORED")) throw invalid("Action blocked");
            db.update("UPDATE recommendation SET status=? WHERE id=?",result.status(),result.id());
            access.audit(agent.tenant(),agent.id(),result.status(),result.id()+" "+result.detail());
        }
        return Map.of("received",true);
    }
}
