-- The sessions of the treadmill (HAS-540): the periods its belt worked, read from its Shelly plug (media.treadmill.*).
-- "Working" is a draw of the plug at or above media.treadmill.working-power (20 W); a pause shorter than
-- media.treadmill.pause (3 minutes) does not split a session.

-- A row is inserted by the first reading that saw the belt work; last_seen_at, energy_wh and last_energy_total are moved
-- by every later reading that sees it work. ended_at is set to last_seen_at - the last reading that saw the belt work -
-- by the first reading after a pause longer than the bound, or after a gap in the readings of the same length: what
-- happened in between is not known. NULL while it lasts: at most one open session. energy_wh is the sum of the steps of
-- aenergy.total of the plug (Wh) between the readings of the session - a counter that went back (the plug restarted)
-- adds nothing for that step; last_energy_total is the counter at the last reading that saw the belt work. No check of
-- the order of the times - the local time of the house goes back an hour once a year
CREATE TABLE treadmill_session
(
    id                BIGSERIAL PRIMARY KEY,
    started_at        TIMESTAMP        NOT NULL,
    last_seen_at      TIMESTAMP        NOT NULL,
    ended_at          TIMESTAMP,
    energy_wh         DOUBLE PRECISION NOT NULL,
    last_energy_total DOUBLE PRECISION NOT NULL
);

-- one treadmill: at most one open session
CREATE UNIQUE INDEX treadmill_session_open ON treadmill_session ((TRUE)) WHERE ended_at IS NULL;

-- the reads of a period: the sessions and the days
CREATE INDEX treadmill_session_started ON treadmill_session (started_at);
