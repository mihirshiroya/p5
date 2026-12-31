# CPU forecast evaluation

The candidate failed the coverage gate. The API continues to use baselines. In a synthetic test with a repeating daily and 30-minute cycle plus a steady upward trend, XGBoost reduced median forecast error, but its upper quantile covered 96.30% of observations. Promotion requires 85–95% coverage. The run did not evaluate latency or critical workload regressions.

| Forecaster | MAE (cores) | RMSE (cores) | WAPE | p90 coverage |
| --- | ---: | ---: | ---: | ---: |
| Yesterday's value at the target minute | 0.028800 | 0.028800 | 2.732% | N/A |
| XGBoost4J 3.5.0 | 0.006406 | 0.010484 | 0.608% | 96.30% |

The worker uses yesterday's point forecast as the WAPE comparator. Its raw coverage field compares observations to that point, without the API's rolling interval calibration.

## Test setup

- One synthetic workload with three replicas, 10,080 consecutive samples at one-minute resolution and a 15-minute CPU forecast horizon.
- Four rolling daily folds, with 5,760 total out-of-sample predictions. Each fold fits through its earliest forecast origin.
- AMD EPYC 9V74, x86-64, Debian 13, four CPU cores available by quota, 32 GiB memory limit, JDK 25.0.5.1, one OpenMP thread.
- This evaluates accuracy on a deterministic workload. Production performance, capacity savings and generalization to other signals remain unmeasured.

## Reproduce

Run this from the repository root with JDK 25 on Linux. It writes a CSV and candidate under a fresh temporary directory. Leave MLFLOW_TRACKING_URI unset for a local run.

```sh
work=$(mktemp -d)
cat > "$work/Generate.java" <<'JAVA'
import java.time.Instant;
class Generate {
    public static void main(String[] args) {
        var start = Instant.parse("2026-12-24T00:00:00Z");
        System.out.println("at,cpu,memory,rps,replicas");
        for (int i = 0; i < 10080; i++) {
            double cpu = .91 + .34 * Math.sin(i * Math.PI / 720)
                + .12 * Math.sin(i * Math.PI / 15) + i * .00002;
            System.out.println(start.plusSeconds(60L * i) + "," + cpu + "," +
                (500 + 80 * cpu) + "," + (500 * cpu) + ",3");
        }
    }
}
JAVA
java "$work/Generate.java" > "$work/metrics.csv"
./gradlew :analytics:train --args="$work/metrics.csv CPU 15 $work/candidate"
cat "$work/candidate/manifest.json"
sha256sum "$work/candidate/model.ubj"
```

The recorded UBJ SHA-256 digest was `2ede3c8f7bcf98a2685dd240ca0f099f60d7645112be76bbe84fd11786fb4400`. Compare each run with its own manifest. Different hardware or native libraries may affect numerical results.
