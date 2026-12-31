CREATE TABLE telemetry (
 workload_id varchar(36) NOT NULL REFERENCES workload, sampled timestamp with time zone NOT NULL,
 cpu double precision NOT NULL, memory double precision NOT NULL, rps double precision, replicas int NOT NULL,
 extra text, PRIMARY KEY(workload_id,sampled)
);
