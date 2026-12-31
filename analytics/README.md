# Forecast worker

Run the training command from the repository root on Linux with JDK 25, glibc and libgomp. Allocate a separate worker process so training does not compete with the API.

```sh
./gradlew :analytics:train --args='data/metrics.csv CPU 15 data/candidate-v1'
```

Provide one workload per input file. Use at least seven consecutive days of UTC minute samples, sorted oldest first. The worker accepts this exact numeric CSV format with no quoted fields. CPU and memory are total demand in cores and MiB across the workload.

```csv
at,cpu,memory,rps,replicas
2026-01-01T00:00:00Z,1.20,580,130,3
2026-01-01T00:01:00Z,1.35,590,145,3
```

Choose CPU, MEMORY or RPS and a horizon of 5 to 1440 minutes. The output directory must be new and its parent must exist. Keep input and output in an access-controlled location. Files under the root data directory are ignored by Git.

The worker trains XGBoost4J median and upper quantile models with four rolling one-day evaluation folds. Each fold fits through its first forecast origin. Training and serving share a single feature transform. The final model uses all available completed labels. The worker writes model.ubj and manifest.json, including a SHA-256 checksum, dataset version, feature schema and per-workload evaluation metrics. A missing WAPE means all observed values were zero.

## Optional tracking

Set MLFLOW_TRACKING_URI to an HTTPS MLflow server. MLFLOW_EXPERIMENT_ID defaults to 0. Supply MLFLOW_TRACKING_TOKEN through a secret manager when needed. Tokenless HTTP is allowed on loopback for development. Tracking sends metrics and model metadata only. Artifacts remain local. If tracking fails after training, inspect the saved candidate before choosing another output directory.

## Serving policy

Training never promotes a model. ModelRegistry provides an in-memory gate per tenant, workload, target and horizon for use by a trusted inference process. The caller must supply measured p95 latency, the worst critical segment regression as a fraction and an authenticated approver. Only load service-owned artifacts with independently trusted checksums. Promotion and rollback state must be persisted by a hosting service to survive a restart.

The control plane can use Baselines directly while no approved registry is connected. Its daily seasonal naive and damped additive Holt-Winters forecasts use rolling error calibration. A gap resets the usable history. Fewer than seven days of data limits scaling to recommendations.
