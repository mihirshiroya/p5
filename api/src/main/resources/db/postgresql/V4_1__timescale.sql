CREATE EXTENSION IF NOT EXISTS timescaledb;
SELECT create_hypertable('telemetry',by_range('sampled',INTERVAL '1 day'));
SELECT add_retention_policy('telemetry', INTERVAL '30 days');
CREATE MATERIALIZED VIEW hourly_usage WITH (timescaledb.continuous) AS
SELECT workload_id,time_bucket(INTERVAL '1 hour',sampled) AS bucket,
       avg(cpu) AS cpu,avg(memory) AS memory,avg(rps) AS rps,count(*) AS samples
FROM telemetry GROUP BY workload_id,bucket WITH NO DATA;
SELECT add_continuous_aggregate_policy('hourly_usage',start_offset=>INTERVAL '2 days',
    end_offset=>INTERVAL '1 hour',schedule_interval=>INTERVAL '1 hour');
