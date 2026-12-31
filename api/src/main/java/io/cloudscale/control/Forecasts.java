package io.cloudscale.control;

import java.util.*;
import io.cloudscale.analytics.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static io.cloudscale.control.Access.*;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/api/v1")
class Forecasts {
    Access access() { return access; }
    Inventory inventory() { return inventory; }
    Metrics metrics() { return metrics; }

    private final Access access;
    final Inventory inventory;
    final Metrics metrics;

    Forecasts(Access access,Inventory inventory,Metrics metrics) {
        this.access=access;
        this.inventory=inventory;
        this.metrics=metrics;
    }

    List<Sample> dataset(Map<String,Object> w,String target) {
        var data=metrics.history(w,14*1440);
        if(data.isEmpty()) throw invalid("Waiting for the first metric batch");
        if("RPS".equals(target) && data.getLast().rps()==null) throw invalid("No request rate was collected");
        // Ignore missing traffic for CPU/memory-only computations. Never train RPS across gaps.
        return data.stream().filter(p->!"RPS".equals(target) || p.rps()!=null)
            .map(p->new Sample(p.at(),p.cpu(),p.memory(),p.rps()==null?0:p.rps(),p.replicas())).toList();
    }

    record Request(@NotNull @Pattern(regexp="CPU|MEMORY|RPS") String target,
                   @Min(5) @Max(1440) int horizonMinutes) {}

    private final tools.jackson.databind.json.JsonMapper json=tools.jackson.databind.json.JsonMapper.builder().build();

    @PostMapping("/workloads/{id}/forecasts")
    Map<String,Object> predict(@PathVariable String id,@Valid @RequestBody Request request) {
        var w=inventory.workload(access.user(),id);
        var forecast=Baselines.forecast(dataset(w,request.target()),request.target(),request.horizonMinutes());
        String uuid=Access.id();
        access.db.update("INSERT INTO prediction VALUES(?,?,?,?)",uuid,id,now(),json.writeValueAsString(forecast));
        Map<String,Object> response=json.convertValue(forecast,new tools.jackson.core.type.TypeReference<>() {});
        response.put("id",uuid);
        return response;
    }

    @GetMapping("/forecasts/{id}")
    Forecast get(@PathVariable String id) {
        var u=access.user();
        var row=access.db.queryForList("SELECT * FROM prediction WHERE id=?",id).stream()
            .findFirst().orElseThrow(Access::missing);
        inventory.workload(u,(String)row.get("workload_id"));
        return json.readValue((String)row.get("forecast"),Forecast.class);
    }

    @GetMapping("/models")
    List<Map<String,String>> models() {
        access.user();
        return List.of(
            Map.of("name","Seasonal naive v1","status","Baseline","description","Same minute yesterday or the last value during warm-up."),
            Map.of("name","Holt-Winters v1","status","Baseline","description","Damped trend and daily seasonality. Selected when rolling MAE improves."),
            Map.of("name","XGBoost","status","Offline","description","Quantile training is isolated. No promoted artifact is served."));
    }

    @GetMapping("/workloads/{id}/backtest")
    Backtest benchmark(@PathVariable String id,@RequestParam String target,@RequestParam int horizonMinutes) {
        var w=inventory.workload(access.user(),id);
        return Baselines.backtest(dataset(w,target),target,horizonMinutes);
    }
}

@RestControllerAdvice
class Problems {
    @ExceptionHandler(IllegalArgumentException.class)
    org.springframework.http.ProblemDetail invalidArgument(IllegalArgumentException error) {
        return org.springframework.http.ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(400),error.getMessage());
    }

    @ExceptionHandler(org.springframework.dao.DuplicateKeyException.class)
    org.springframework.http.ProblemDetail duplicate() {
        return org.springframework.http.ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(409),"Already exists");
    }
}
