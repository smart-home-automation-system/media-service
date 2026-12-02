-- The first migration of the database home-automation-media (HAS-534): the state of the televisions of
-- media.televisions[] and their sessions. Its first run also proves the grant on the schema public: Flyway creates its
-- history table there. A television is kept by its id in media.televisions[] - the list of the service, not the device
-- registry.

-- The current state of every television ever read: one row, inserted at its first reading that answered; powered and
-- changed_at move only when the state changed, last_checked_at with every reading that answered (a failed reading moves
-- nothing - it is not known, never off)
CREATE TABLE television_state
(
    television_id   INTEGER PRIMARY KEY,
    powered         BOOLEAN   NOT NULL,
    changed_at      TIMESTAMP NOT NULL,
    last_checked_at TIMESTAMP NOT NULL
);

-- A session of a television switched on: inserted by the first reading that saw it on, last_seen_at moved by every
-- reading that sees it on, ended_at set by the reading that saw it off - or to its last_seen_at, when the readings had a
-- gap of more than 5 minutes. NULL while it lasts: at most one open session a television. No check of the order of the
-- times - the local time of the house goes back an hour once a year
CREATE TABLE television_session
(
    id            BIGSERIAL PRIMARY KEY,
    television_id INTEGER   NOT NULL,
    started_at    TIMESTAMP NOT NULL,
    last_seen_at  TIMESTAMP NOT NULL,
    ended_at      TIMESTAMP
);

CREATE UNIQUE INDEX television_session_open ON television_session (television_id) WHERE ended_at IS NULL;

-- the usage reads to come (HAS-535): the sessions of a television over a period
CREATE INDEX television_session_started ON television_session (television_id, started_at);
