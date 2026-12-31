package io.cloudscale.control;

import java.time.Instant;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static io.cloudscale.control.Access.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Inventory {
    private final Access access;
    private final JdbcTemplate db;
    private final JsonMapper json;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private Execution execution;

    Inventory(Access access, JsonMapper json) {
        this.access=access;
        this.db=access.db;
        this.json=json;
    }

    record Cluster(String id,String name,Instant lastSeen,boolean demo) {}
    record Register(@NotBlank @Size(max=100) String name) {}
    record Agent(String id,String tenant) {}
    record Spec(@NotBlank @Size(max=63) String namespace,@NotBlank @Size(max=253) String name,
                @NotBlank @Size(max=64) String kind,@Min(0) int replicas,
                @PositiveOrZero double cpuRequest,@PositiveOrZero double memoryRequest,
                @PositiveOrZero Integer hpaMin,@Positive Integer hpaMax,@Min(0) int capacity) {}
    record Snapshot(@NotNull @Size(max=20000) List<@NotNull @Valid Spec> workloads, @NotNull JsonNode inventory) {}

    @GetMapping("/clusters")
    List<Cluster> clusters() {
        var u=access.user();
        return db.query("SELECT * FROM cluster WHERE tenant=? ORDER BY name",(rs,i)->
            new Cluster(rs.getString("id"),rs.getString("name"),
                rs.getObject("seen")==null?null:Instant.ofEpochMilli(rs.getLong("seen")),rs.getBoolean("demo")),u.tenant());
    }

    @PostMapping("/demo")
    Map<String,String> demo() {
        var u=access.user(); u.require();
        String existing=db.queryForList("SELECT id FROM cluster WHERE tenant=? AND demo",String.class,u.tenant())
            .stream().findFirst().orElse(null);
        if(existing!=null) return Map.of("id",existing);
        String cluster=id();
        db.update("INSERT INTO cluster(id,tenant,name,demo) VALUES(?,?,?,true)",cluster,u.tenant(),"us-east-1");
        sync(cluster,new Snapshot(List.of(
            new Spec("production","checkout-api","Deployment",3,.4,384,2,12,10),
            new Spec("production","payments","Deployment",4,.5,512,2,16,12),
            new Spec("production","worker","Deployment",2,.5,384,1,8,8),
            new Spec("staging","catalog","Deployment",3,.5,256,1,8,6)
        ),json.createObjectNode()));
        access.audit(u,"demo","Created sample inventory");
        return Map.of("id",cluster);
    }

    @PostMapping("/clusters")
    Map<String,String> register(@Valid @RequestBody Register input) {
        var u=access.user(); u.require();
        String id=id(), raw=token();
        db.update("INSERT INTO cluster(id,tenant,name,enrollment,expires) VALUES(?,?,?,?,?)",
            id,u.tenant(),input.name(),digest(raw),now()+900000);
        access.audit(u,"register",id);
        return Map.of("id",id,"token",raw,"command",
            "helm upgrade --install cloudscale deploy/agent -n cloudscale --create-namespace --set-string endpoint=https://control.example --set-string secretName=cloudscale-agent");
    }

    @PostMapping("/agent/enroll")
    Map<String,String> enroll(@RequestHeader("Authorization") String auth) {
        var agent=resolve(auth,true);
        String credential=token();
        db.update("UPDATE cluster SET credential=?,enrollment=null WHERE id=?",digest(credential),agent.id());
        access.audit(agent.tenant(),agent.id(),"enroll","Agent connected");
        return Map.of("token",credential,"clusterId",agent.id());
    }

    Agent resolve(String auth,boolean enroll) {
        if(!auth.startsWith("Bearer ")) throw unauthorized();
        String lookup=enroll?"enrollment=? AND expires>?":"credential=? AND demo=false";
        String hash=digest(auth.substring(7));
        var principal=db.query("SELECT id,tenant FROM cluster WHERE "+lookup+" FOR UPDATE",
            (rs,i)->new Agent(rs.getString(1),rs.getString(2)),enroll?new Object[]{hash,now()}:new Object[]{hash})
            .stream().findFirst().orElseThrow(Access::unauthorized);
        access.bind(principal.tenant());
        return principal;
    }

    @PostMapping("/agent/heartbeat")
    Map<String,?> heartbeat(@RequestHeader("Authorization") String auth,@Valid @RequestBody Snapshot snapshot) {
        var agent=resolve(auth,false);
        sync(agent.id(),snapshot);
        return Map.of("commands",execution.dispatch(agent));
    }

    void sync(String cluster,Snapshot snapshot) {
        db.update("UPDATE cluster SET seen=?,inventory=? WHERE id=?",now(),json.writeValueAsString(snapshot.inventory()),cluster);
        db.update("UPDATE workload SET active=false WHERE cluster_id=?",cluster);
        for(var w:snapshot.workloads()) {
            int count=db.update("""
                UPDATE workload SET active=true,replicas=?,cpu=?,memory=?,hpa_min=?,hpa_max=?,capacity=?
                WHERE cluster_id=? AND namespace=? AND name=? AND kind=?
                """,w.replicas(),w.cpuRequest(),w.memoryRequest(),w.hpaMin(),w.hpaMax(),w.capacity(),
                cluster,w.namespace(),w.name(),w.kind());
            if(count==0) db.update("""
                INSERT INTO workload(id,cluster_id,namespace,name,kind,replicas,cpu,memory,hpa_min,hpa_max,capacity)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """,id(),cluster,w.namespace(),w.name(),w.kind(),w.replicas(),w.cpuRequest(),
                w.memoryRequest(),w.hpaMin(),w.hpaMax(),w.capacity());
        }
    }

    @GetMapping("/clusters/{id}/inventory")
    JsonNode inventory(@PathVariable String id) {
        var u=access.user();
        if(!u.scope().equals("*")) throw denied();
        String data=db.queryForList("SELECT coalesce(inventory,'{}') FROM cluster WHERE tenant=? AND id=?",
            String.class,u.tenant(),id).stream().findFirst().orElseThrow(Access::missing);
        return json.readTree(data);
    }

    @GetMapping("/clusters/{id}/workloads")
    List<Map<String,Object>> workloads(@PathVariable String id) {
        var u=access.user();
        return db.queryForList("""
            SELECT w.id,w.name,w.kind,w.namespace,w.replicas,w.cpu AS "cpuRequest",w.memory AS "memoryRequest",
            w.hpa_min AS "hpaMin",w.hpa_max AS "hpaMax",w.capacity
            FROM workload w JOIN cluster c ON c.id=w.cluster_id
            WHERE c.tenant=? AND c.id=? AND w.active AND (?='*' OR w.namespace=?) ORDER BY w.namespace,w.name
            """,u.tenant(),id,u.scope(),u.scope());
    }

    Map<String,Object> workload(User u,String id) {
        access.bind(u.tenant());
        return db.queryForList("""
            SELECT w.*,c.seen,c.demo FROM workload w JOIN cluster c ON c.id=w.cluster_id
            WHERE c.tenant=? AND w.id=? AND w.active AND (?='*' OR w.namespace=?)
            """,u.tenant(),id,u.scope(),u.scope()).stream().findFirst().orElseThrow(Access::missing);
    }
}
