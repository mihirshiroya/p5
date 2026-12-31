package io.cloudscale.control;

import io.cloudscale.analytics.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static io.cloudscale.control.Access.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Policies {
    final Forecasts forecasts;
    final JdbcTemplate db;
    final Access access;
    final JsonMapper json;

    Policies(Forecasts forecasts,JsonMapper json) {
        this.forecasts=forecasts;
        this.json=json;
        this.access=forecasts.access();
        this.db=access.db;
    }

    Inventory.Agent resolve(String auth) { return forecasts.inventory().resolve(auth,false); }
    Map<String,Object> scope(User u,String id) { return forecasts.inventory().workload(u,id); }

    @GetMapping("/workloads/{id}/policy")
    Policy get(@PathVariable String id) { return read(scope(access.user(),id)); }

    Policy read(Map<String,Object> w) {
        return db.queryForList("SELECT settings FROM scaling_policy WHERE workload_id=?",String.class,w.get("id"))
            .stream().map(s->json.readValue(s,Policy.class)).findFirst().orElseGet(()->{
                boolean demo=(boolean)w.get("demo");
                double cpu=(double)w.get("cpu");
                return new Policy(1,12,demo?.4:.6,cpu>0?cpu:.5,350,5,4,demo?"RECOMMEND":"OBSERVE");
            });
    }

    void lock(String tenant) {
        db.queryForObject("SELECT id FROM organization WHERE id=? FOR UPDATE",String.class,tenant);
    }

    @PutMapping("/workloads/{id}/policy")
    Policy save(@PathVariable String id,@RequestBody Policy p) {
        var u=access.user(); u.require("SRE");
        lock(u.tenant()); scope(u,id);
        if(p.mode().equals("AUTOMATIC")) throw invalid("Automatic operation disabled");
        db.update("DELETE FROM scaling_policy WHERE workload_id=?",id);
        db.update("INSERT INTO scaling_policy VALUES(?,?)",id,json.writeValueAsString(p));
        db.update("UPDATE recommendation SET status='SUPERSEDED' WHERE workload_id=? AND status IN ('PENDING','QUEUED')",id);
        access.audit(u,"policy",id+" "+json.writeValueAsString(p));
        return p;
    }

    boolean frozen(String tenant) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT frozen FROM organization WHERE id=?",Boolean.class,tenant));
    }

    Scaling.Decision evaluate(String tenant,Map<String,Object> w) {
        var now=Instant.now();
        var data=forecasts.dataset(w,"CPU");
        var cpu=Baselines.forecast(data,"CPU",15);
        Forecast rps=null;
        var raw=forecasts.metrics().history(w,14*1440);
        if(raw.stream().allMatch(p->p.rps()!=null)) rps=Baselines.forecast(data,"RPS",15);
        Long last=db.queryForObject("SELECT max(approved) FROM recommendation WHERE workload_id=? AND status<>'QUEUED'",Long.class,w.get("id"));
        int max=w.get("hpa_max")==null?Integer.MAX_VALUE:(int)w.get("hpa_max");
        int current=(int)w.get("replicas");
        boolean demo=(boolean)w.get("demo");
        var ctx=new Scaling.Context(now,current,(int)w.get("capacity"),max,
            demo || (long)w.get("seen")>now.toEpochMilli()-120000,frozen(tenant),false,
            last==null?null:Instant.ofEpochMilli(last),0,0,false);
        var policy=read(w);
        var d=Scaling.decide(policy,cpu,rps,ctx);
        if(!d.approvable()) return d;
        var reasons=new ArrayList<>(d.reasons());
        Integer floor=(Integer)w.get("hpa_min");
        boolean allowed=demo || (floor!=null && floor>0 && d.desired()>floor &&
            d.desired()<=floor+Math.min(floor,4) && policy.cpuRequest()==(double)w.get("cpu") &&
            Set.of("Deployment","StatefulSet").contains(w.get("kind")));
        if(!allowed) reasons.add("Requires matching CPU request and a supported HPA floor increase");
        if(demo) reasons.add("Sample cluster: approval is simulated");
        return new Scaling.Decision(d.desired(),d.action(),allowed,false,reasons,d.expiresAt());
    }

    record Item(String id,String workloadId,int desired,String action,boolean approvable,List<String> reasons,
                Instant expiresAt,String status,Instant at) {}

    Item item(String id,String wid,Scaling.Decision d,String status,long at) {
        if(Set.of("PENDING","QUEUED").contains(status) && !d.expiresAt().isAfter(Instant.now())) status="EXPIRED";
        return new Item(id,wid,d.desired(),d.action(),status.equals("PENDING"),d.reasons(),d.expiresAt(),status,Instant.ofEpochMilli(at));
    }

    @PostMapping("/workloads/{id}/recommendations")
    Item recommend(@PathVariable String id) {
        var u=access.user(); u.require("SRE","DEVELOPER");
        lock(u.tenant());
        var w=scope(u,id);
        var d=evaluate(u.tenant(),w);
        var row=item(Access.id(),id,d,d.approvable()?"PENDING":"OBSERVED",now());
        db.update("""
            INSERT INTO recommendation(id,workload_id,created,requester,decision,status,expires,baseline,desired)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,row.id(),id,row.at().toEpochMilli(),u.email(),json.writeValueAsString(d),row.status(),
            d.expiresAt().toEpochMilli(),w.get("hpa_min"),d.desired());
        access.audit(u,"evaluate",row.id()+" "+String.join(", ",d.reasons()));
        return row;
    }

    @GetMapping("/recommendations")
    List<Item> queue() {
        var u=access.user();
        return db.query("""
            SELECT r.* FROM recommendation r JOIN workload w ON w.id=r.workload_id
            JOIN cluster c ON w.cluster_id=c.id WHERE c.tenant=? AND (?='*' OR w.namespace=?)
            ORDER BY r.created DESC LIMIT 500
            """,(rs,i)->item(rs.getString("id"),rs.getString("workload_id"),
            json.readValue(rs.getString("decision"),Scaling.Decision.class),rs.getString("status"),rs.getLong("created")),
            u.tenant(),u.scope(),u.scope());
    }
}
