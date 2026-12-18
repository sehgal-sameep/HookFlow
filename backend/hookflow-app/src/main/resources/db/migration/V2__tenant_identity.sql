CREATE TABLE hookflow.tenants (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL,
    active boolean NOT NULL DEFAULT true
);
CREATE TABLE hookflow.users (
    id uuid PRIMARY KEY,
    email varchar(254) NOT NULL UNIQUE CHECK (email = lower(email)),
    password_hash text NOT NULL,
    active boolean NOT NULL DEFAULT true,
    platform_admin boolean NOT NULL DEFAULT false
);
CREATE TABLE hookflow.memberships (
    tenant_id uuid NOT NULL REFERENCES hookflow.tenants,
    user_id uuid NOT NULL REFERENCES hookflow.users,
    role text NOT NULL CHECK (role IN ('TENANT_ADMIN','DEVELOPER')),
    PRIMARY KEY (tenant_id, user_id)
);
CREATE TABLE hookflow.api_keys (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES hookflow.tenants,
    name varchar(120) NOT NULL,
    digest bytea NOT NULL UNIQUE CHECK (octet_length(digest) = 32),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX api_keys_tenant_idx ON hookflow.api_keys (tenant_id, created_at);
