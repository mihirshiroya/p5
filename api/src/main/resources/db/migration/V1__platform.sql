CREATE TABLE organization (
    id varchar(36) PRIMARY KEY,
    name varchar(120) NOT NULL,
    frozen boolean NOT NULL DEFAULT false
);
