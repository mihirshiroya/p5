CREATE TABLE prediction (
 id varchar(36) PRIMARY KEY, workload_id varchar(36) NOT NULL REFERENCES workload,
 created bigint NOT NULL, forecast text NOT NULL
);
CREATE INDEX prediction_history ON prediction(workload_id, created);
