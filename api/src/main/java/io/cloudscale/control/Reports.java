package io.cloudscale.control;

import java.util.List;
import io.cloudscale.analytics.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import static java.nio.charset.StandardCharsets.UTF_8;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/api/v1")
class Reports {
    private final Forecasts forecasts;
    private final Policies policies;
    Reports(Forecasts forecasts, Policies policies) {
        this.forecasts=forecasts;
        this.policies=policies;
    }

    record Scenario(@NotBlank String workloadId,@Min(5) @Max(1440) int horizonMinutes) {}

    @PostMapping("/simulations")
    List<Simulator.Result> simulate(@RequestBody @Valid Scenario request) {
        var w=forecasts.inventory().workload(forecasts.access().user(),request.workloadId());
        return Simulator.run(forecasts.dataset(w,"RPS"),policies.read(w),request.horizonMinutes());
    }

    @GetMapping(value="/reports",produces="text/csv")
    ResponseEntity<StreamingResponseBody> csv(@RequestParam String workloadId) {
        var u=forecasts.access().user();
        var w=forecasts.inventory().workload(u,workloadId);
        var data=forecasts.metrics().history(w,14*1440);
        forecasts.access().audit(u,"export",workloadId);
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=telemetry.csv")
            .body(out->{
                out.write("at,cpu,memory,rps,replicas\r\n".getBytes(UTF_8));
                for(var row:data) {
                    String line=row.at()+","+row.cpu()+","+row.memory()+","+
                        (row.rps()==null?"":row.rps())+","+row.replicas()+"\r\n";
                    out.write(line.getBytes(UTF_8));
                }
            });
    }
}
