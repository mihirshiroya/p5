CREATE TABLE member (
 email varchar(254) PRIMARY KEY, tenant varchar(36) NOT NULL REFERENCES organization,
 name varchar(100) NOT NULL, password_hash varchar(255) NOT NULL,
 role varchar(20) NOT NULL, scope varchar(63) NOT NULL, team varchar(100) NOT NULL DEFAULT 'Default'
);
CREATE TABLE invitation (
 digest varchar(64) PRIMARY KEY, tenant varchar(36) NOT NULL REFERENCES organization,
 email varchar(254) NOT NULL, role varchar(20) NOT NULL, scope varchar(63) NOT NULL, expires bigint NOT NULL
);
CREATE TABLE api_key (
 digest varchar(64) PRIMARY KEY, email varchar(254) NOT NULL REFERENCES member,
 scope varchar(63) NOT NULL, expires bigint NOT NULL
);
CREATE TABLE audit (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, tenant varchar(36) NOT NULL REFERENCES organization,
 occurred bigint NOT NULL, actor varchar(254) NOT NULL, action varchar(80) NOT NULL, detail text NOT NULL
);
CREATE INDEX audit_tenant ON audit(tenant,id);
