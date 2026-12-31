CREATE TABLE incident (
 id varchar(36) PRIMARY KEY, workload_id varchar(36) NOT NULL REFERENCES workload,
 occurred bigint NOT NULL, metric varchar(16) NOT NULL, summary text NOT NULL,
 status varchar(24) NOT NULL, UNIQUE(workload_id,occurred,metric)
);
