package io.cloudscale.control;

import io.cloudscale.analytics.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.bind.annotation.*;
import static io.cloudscale.control.Access.*;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/api/v1")
class Incidents {
    private final Forecasts forecasts;
    private final Access access;
    private final JdbcTemplate db;

    Incidents(Forecasts forecasts) {
        this.forecasts=forecasts;
        access=forecasts.access();
        db=access.db;
    }

    @GetMapping("/anomalies")
    List<Anomalies.Finding> anomalies(@RequestParam String workloadId) {
        var w=forecasts.inventory().workload(access.user(),workloadId);
        return Anomalies.detect(forecasts.dataset(w,"CPU"));
    }

    @TransactionalEventListener
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void detect(Ingested event) {
        var agent=new User("detector","","",event.tenant(),"AGENT",event.namespace());
        var w=forecasts.inventory().workload(agent,event.workloadId());
        var rows=forecasts.metrics().history(w,1440).stream()
            .map(p->new Sample(p.at(),p.cpu(),p.memory(),p.rps()==null?0:p.rps(),p.replicas())).toList();
        for(var f:Anomalies.detect(rows)) {
            if(!"CRITICAL".equals(f.severity())) continue;
            String id=id();
            if(db.update("INSERT INTO incident VALUES(?,?,?,?,?,?) ON CONFLICT DO NOTHING",id,event.workloadId(),
                f.at().toEpochMilli(),f.metric(),f.summary(),"OPEN")==1)
                access.audit(agent,"incident",id+" "+f.summary());
        }
    }

    record Incident(String id,String summary,String status,Instant at) {}

    @GetMapping("/incidents")
    List<Incident> list(@RequestParam String workloadId) {
        forecasts.inventory().workload(access.user(),workloadId);
        return db.query("SELECT * FROM incident WHERE workload_id=? ORDER BY occurred DESC LIMIT 100",
            (rs,i)->new Incident(rs.getString("id"),rs.getString("summary"),rs.getString("status"),
                Instant.ofEpochMilli(rs.getLong("occurred"))),workloadId);
    }

    @Transactional
    @PostMapping("/incidents/{id}/{action:acknowledge|resolve}")
    void change(@PathVariable String id,@PathVariable String action) {
        var u=access.user(); u.require("SRE");
        String wid=db.queryForList("SELECT workload_id FROM incident WHERE id=?",String.class,id)
            .stream().findFirst().orElseThrow(Access::missing);
        forecasts.inventory().workload(u,wid);
        String status=action.equals("resolve")?"RESOLVED":"ACKNOWLEDGED";
        if(db.update("UPDATE incident SET status=? WHERE id=? AND status<>'RESOLVED' AND status<>?",status,id,status)==1)
            access.audit(u,action,id);
    }
}
