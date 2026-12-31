package io.cloudscale.control;

import java.util.*;
import io.cloudscale.analytics.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static io.cloudscale.control.Access.*;

@RestController
@RequestMapping("/api/v1")
class Forecasts {
    final Access access;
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
