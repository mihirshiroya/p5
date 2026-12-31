ALTER TABLE organization ADD COLUMN cpu_price double precision NOT NULL DEFAULT 0.04;
ALTER TABLE organization ADD COLUMN gib_price double precision NOT NULL DEFAULT 0.005;
ALTER TABLE organization ADD COLUMN budget double precision NOT NULL DEFAULT 0;
