CREATE TABLE cluster (
 id varchar(36) PRIMARY KEY, tenant varchar(36) NOT NULL REFERENCES organization,
 name varchar(100) NOT NULL, demo boolean NOT NULL DEFAULT false,
 enrollment varchar(64) UNIQUE, expires bigint, credential varchar(64) UNIQUE,
 seen bigint, inventory text, UNIQUE(tenant,name)
);
CREATE TABLE workload (
 id varchar(36) PRIMARY KEY, cluster_id varchar(36) NOT NULL REFERENCES cluster,
 namespace varchar(63) NOT NULL, name varchar(253) NOT NULL, kind varchar(64) NOT NULL,
 replicas int NOT NULL, cpu double precision NOT NULL, memory double precision NOT NULL,
 hpa_min int, hpa_max int, capacity int NOT NULL, active boolean NOT NULL DEFAULT true,
 UNIQUE(cluster_id,namespace,name,kind)
);
