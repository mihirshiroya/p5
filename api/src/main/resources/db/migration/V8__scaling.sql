CREATE TABLE scaling_policy (
 workload_id varchar(36) PRIMARY KEY REFERENCES workload, settings text NOT NULL
);
CREATE TABLE recommendation (
 id varchar(36) PRIMARY KEY, workload_id varchar(36) NOT NULL REFERENCES workload,
 created bigint NOT NULL, requester varchar(254) NOT NULL, decision text NOT NULL,
 status varchar(24) NOT NULL, expires bigint NOT NULL, baseline int, desired int NOT NULL,
 idem varchar(128), approved bigint, lease_until bigint
);
CREATE INDEX recommendation_history ON recommendation(workload_id,created);
