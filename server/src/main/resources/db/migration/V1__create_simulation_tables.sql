-- A simulation: what was asked for, and how far it has got.
CREATE TABLE simulation (
    id             UUID PRIMARY KEY,
    -- The settings of the simulation, as a JSON document.
    spec           JSONB       NOT NULL,
    status         TEXT        NOT NULL
        CHECK (status IN ('QUEUED', 'RUNNING', 'FINISHED', 'STOPPED', 'FAILED', 'INTERRUPTED')),
    completed_runs INTEGER     NOT NULL DEFAULT 0 CHECK (completed_runs >= 0),
    -- The run the simulation stops at. Continuing a simulation raises it.
    target_runs    INTEGER     NOT NULL CHECK (target_runs >= 1),
    -- Why the simulation failed, if it did.
    error          TEXT,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL
);

CREATE INDEX simulation_status_created_at ON simulation (status, created_at);

-- What each run of a simulation reported.
CREATE TABLE run_summary (
    simulation_id      UUID             NOT NULL REFERENCES simulation (id) ON DELETE CASCADE,
    run                INTEGER          NOT NULL CHECK (run >= 1),
    particle_count     BIGINT           NOT NULL,
    mean_energy        DOUBLE PRECISION NOT NULL,
    max_energy         DOUBLE PRECISION NOT NULL,
    total_energy       DOUBLE PRECISION NOT NULL,
    mean_charge        DOUBLE PRECISION NOT NULL,
    -- Number of particles per charge bin, from the lowest charge to the highest.
    charge_histogram   BIGINT[]         NOT NULL,
    decay_mode         TEXT             NOT NULL,
    -- A random sample of the beam, and of the run's collisions, as JSON arrays.
    sample             JSONB            NOT NULL,
    example_collisions JSONB            NOT NULL,
    PRIMARY KEY (simulation_id, run)
);

-- Where the beam of a simulation was saved, and after which run.
CREATE TABLE beam_snapshot (
    simulation_id  UUID        NOT NULL REFERENCES simulation (id) ON DELETE CASCADE,
    run            INTEGER     NOT NULL CHECK (run >= 0),
    location       TEXT        NOT NULL,
    particle_count BIGINT      NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (simulation_id, run)
);
