package io.cloudscale.control;

import io.cloudscale.analytics.*;
import java.time.Duration;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

@RestController
@RequestMapping("/api/v1")
class Assistant {
    private final Forecasts forecasts;
    private final Pricing pricing;
    private final OllamaChatModel model;

    Assistant(Forecasts forecasts,Pricing pricing,@Value("${OLLAMA_MODEL:}") String name,
              @Value("${OLLAMA_URL:http://localhost:11434}") String url) {
        this.forecasts=forecasts;
        this.pricing=pricing;
        if(name.isBlank()) {
            model=null;
        } else {
            var transport=new JdkClientHttpRequestFactory();
            transport.setReadTimeout(Duration.ofSeconds(15));
            var api=OllamaApi.builder().baseUrl(url)
                .restClientBuilder(RestClient.builder().requestFactory(transport)).build();
            model=OllamaChatModel.builder().ollamaApi(api)
                .options(OllamaChatOptions.builder().model(name).build()).build();
        }
    }

    @GetMapping("/workloads/{id}/drift")
    Drift.Report inspect(@PathVariable String id,@RequestParam String target) {
        var w=forecasts.inventory().workload(forecasts.access().user(),id);
        return Drift.inspect(forecasts.dataset(w,target),target);
    }

    record Question(@NotBlank String workloadId,@NotBlank @Size(max=500) String question) {}
    record Answer(String answer,List<String> sources) {}

    @PostMapping("/copilot")
    Answer ask(@Valid @RequestBody Question q) {
        var w=forecasts.inventory().workload(forecasts.access().user(),q.workloadId());
        var rows=forecasts.dataset(w,"CPU");
        var latest=rows.getLast();
        var forecast=Baselines.forecast(rows,"CPU",15);
        var cost=pricing.estimate(q.workloadId());
        var sources=List.of("Workload totals at "+latest.at(),"CPU baseline "+forecast.modelVersion(),
            "Organisation price book and "+rows.size()+" observed minutes");
        String usage=String.format(Locale.ROOT,
            "The latest sample shows %.3f CPU cores and %.1f MiB across %d replicas. The 15-minute CPU p90 is %.3f cores.",
            latest.cpu(),latest.memory(),latest.replicas(),forecast.p90());
        String spend=String.format(Locale.ROOT,
            "Estimated spend is $%.2f ($%.2f CPU and $%.2f memory). Potential savings are $%.2f. %s",
            cost.total(),cost.cpuCost(),cost.memoryCost(),cost.estimatedSavings(),cost.assumptions());
        // No tools, arbitrary lookups, other tenants, log text or workload names reach the model.
        if(model!=null) {
            try {
                var answer=model.call("Read-only monitoring assistant. Use only the following measured facts. "
                    +"Never claim actions or invent facts. "+usage+" "+spend+"\nUser question: "+q.question());
                if(answer!=null && !answer.isBlank()) return new Answer(answer,sources);
            } catch(RuntimeException unavailable) {
                return new Answer("Local model unavailable. "+usage+" "+spend,sources);
            }
        }
        boolean money=q.question().toLowerCase(Locale.ROOT).matches("(?s).*(cost|spend|price|sav|budget).*");
        return new Answer("Read-only summary · "+(money?spend+" "+usage:usage+" "+spend),sources);
    }
}
