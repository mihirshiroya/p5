package io.cloudscale.control;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static io.cloudscale.control.Access.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Metrics {
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final Access access;
    private final Inventory inventory;
    private final JsonMapper json;
    private final JdbcTemplate db;

    Metrics(Access access, Inventory inventory, JsonMapper json, org.springframework.context.ApplicationEventPublisher publisher) {
        this.publisher=publisher;
        this.access=access;
        this.inventory=inventory;
        this.json=json;
        db=access.db;
    }

    record Data(@NotBlank String namespace,@NotBlank String name,@NotBlank String kind,
                @NotNull Instant at,@NotNull @PositiveOrZero Double cpu,@NotNull @PositiveOrZero Double memory,
                @PositiveOrZero Double rps,@NotNull @Min(0) Integer replicas,
                @Size(max=100) Map<@Size(max=100) String,@NotNull Double> extra) {}
    record Batch(@Size(min=1,max=5000) @NotNull List<@NotNull @Valid Data> samples) {}
    record Point(Instant at,double cpu,double memory,Double rps,int replicas) {}

    @PostMapping("/agent/metrics")
    void ingest(@RequestHeader("Authorization") String auth,@RequestBody @Valid Batch batch) {
        var agent=inventory.resolve(auth,false);
        var ids=new HashMap<List<String>,String>();
        db.queryForList("SELECT * FROM workload WHERE cluster_id=?",agent.id()).forEach(w ->
            ids.put(List.of((String)w.get("namespace"),(String)w.get("name"),(String)w.get("kind")),(String)w.get("id")));
        var events=new HashSet<Ingested>();
        var rows=new ArrayList<Object[]>();
        for(var s:batch.samples()) {
            String wid=ids.get(List.of(s.namespace(),s.name(),s.kind()));
            if(wid==null) throw invalid("Unknown workload");
            if(s.at().isAfter(Instant.now().plusSeconds(60)) || s.at().isBefore(Instant.now().minus(30,ChronoUnit.DAYS))
                || !Double.isFinite(s.cpu()) || !Double.isFinite(s.memory()) || s.rps()!=null && !Double.isFinite(s.rps())
                || s.extra()!=null && s.extra().values().stream().anyMatch(v->!Double.isFinite(v)))
                throw invalid("Invalid timestamp or sample");
            var at=s.at().truncatedTo(ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC);
            events.add(new Ingested(agent.tenant(),s.namespace(),wid));
            rows.add(new Object[]{wid,at,s.cpu(),s.memory(),s.rps(),s.replicas(),json.writeValueAsString(s.extra())});
        }
        db.batchUpdate("INSERT INTO telemetry VALUES(?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",rows);
        events.forEach(publisher::publishEvent);
    }

    @GetMapping("/metrics/query")
    List<Point> query(@RequestParam String workloadId,@RequestParam(defaultValue="60") int minutes) {
        if(minutes<1 || minutes>43200) throw invalid("Range must be 1 to 43200 minutes");
        var w=inventory.workload(access.user(),workloadId);
        var all=history(w,minutes);
        if(all.size()<=1440) return all;
        // Retain the CPU peak and its contemporaneous values in each display bucket.
        var peaks=new ArrayList<Point>();
        int stride=Math.ceilDiv(minutes,1440);
        for(int i=0;i<all.size();i+=stride) {
            peaks.add(Collections.max(all.subList(i,Math.min(i+stride,all.size())),Comparator.comparingDouble(Point::cpu)));
        }
        return peaks;
    }

    List<Point> history(Map<String,Object> w,int minutes) {
        var end=Instant.now().truncatedTo(ChronoUnit.MINUTES);
        if(Boolean.TRUE.equals(w.get("demo"))) return demo(w,minutes,end);
        return db.query("""
            SELECT sampled,cpu,memory,rps,replicas FROM telemetry
            WHERE workload_id=? AND sampled>? AND sampled<=? ORDER BY sampled
            """,(rs,i)->new Point(rs.getTimestamp(1).toInstant(),rs.getDouble(2),rs.getDouble(3),
                rs.getObject(4,Double.class),rs.getInt(5)),w.get("id"),
                end.minusSeconds(60L*minutes).atOffset(ZoneOffset.UTC),end.atOffset(ZoneOffset.UTC));
    }

    // Clock-driven synthetic history stays isolated from real ingestion and write credentials.
    private List<Point> demo(Map<String,Object> w,int minutes,Instant end) {
        var points=new ArrayList<Point>();
        int seed=w.get("name").hashCode();
        for(int i=minutes-1;i>=0;i--) {
            Instant at=end.minusSeconds(i*60L);
            long t=at.getEpochSecond()/60;
            double wave=.17*Math.sin(t*Math.PI/15)+.09*Math.sin(t*Math.PI/6)+.15*Math.sin(t*Math.PI/720);
            double cpu=.98+wave+new Random(seed+t*7919).nextGaussian()*.055;
            points.add(new Point(at,cpu,610+90*cpu,500*cpu,(int)w.get("replicas")));
        }
        return points;
    }
}
