package io.cloudscale.control;

import io.cloudscale.analytics.Costs;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class Pricing {
    private final Forecasts forecasts;
    private final Access access;
    Pricing(Forecasts forecasts) { this.forecasts=forecasts; access=forecasts.access(); }

    record Prices(@NotNull @DecimalMin("0") @DecimalMax("100000") Double cpuHourPrice,
                  @NotNull @DecimalMin("0") @DecimalMax("100000") Double gibHourPrice,
                  @NotNull @DecimalMin("0") @DecimalMax("1000000000000") Double budget) {}

    @GetMapping("/pricing")
    Prices read() {
        return access.db.queryForObject("SELECT cpu_price,gib_price,budget FROM organization WHERE id=?",
            (rs,i)->new Prices(rs.getDouble(1),rs.getDouble(2),rs.getDouble(3)),access.user().tenant());
    }

    @Transactional
    @PutMapping("/pricing")
    Prices save(@RequestBody @Valid Prices p) {
        var u=access.user(); u.require("FINOPS");
        access.db.update("UPDATE organization SET cpu_price=?,gib_price=?,budget=? WHERE id=?",
            p.cpuHourPrice(),p.gibHourPrice(),p.budget(),u.tenant());
        access.audit(u,"pricing",p.toString());
        return p;
    }

    @GetMapping("/costs")
    Costs.Estimate estimate(@RequestParam String workloadId) {
        var w=forecasts.inventory().workload(access.user(),workloadId);
        var p=read();
        return Costs.estimate(forecasts.dataset(w,"CPU"),(double)w.get("cpu"),(double)w.get("memory"),
            p.cpuHourPrice(),p.gibHourPrice());
    }
}
