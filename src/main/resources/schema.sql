-- Works on H2 and PostgreSQL.
create table if not exists exception_case (
    case_id    varchar(64) primary key,
    status     varchar(32) not null,
    created_at varchar(40) not null,
    body       varchar(65535) not null
);
create index if not exists exception_case_status on exception_case (status, created_at);

-- Insert-only audit chain: seq is the key, so the chain cannot fork.
create table if not exists audit_log (
    seq       bigint primary key,
    case_id   varchar(64) not null,
    event     varchar(32) not null,
    actor     varchar(64) not null,
    detail    varchar(4000) not null,
    occurred_at varchar(40) not null,
    prev_hash char(64) not null,
    hash      char(64) not null
);
create index if not exists audit_log_case on audit_log (case_id, seq);

-- One row per partner file that runs in the background. The file text is removed when the job ends.
create table if not exists intake_job (
    job_id       varchar(64) primary key,
    submitted_by varchar(64) not null,
    state        varchar(16) not null,
    body         varchar(600000),
    claims_total integer not null,
    claims_done  integer not null,
    attempts     integer not null,
    report       varchar(600000),
    error        varchar(200),
    created_at   varchar(40) not null,
    finished_at  varchar(40)
);
create index if not exists intake_job_state on intake_job (state, created_at);
