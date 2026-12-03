-- The television rule of the treadmill (HAS-538): the LG of the bedroom follows the plug of the treadmill - woken and
-- switched to its input when the plug is switched on, switched off once the belt has not worked for media.treadmill.
-- off-after (10 minutes) without a break. One row, the state of the rule and its switch, so a restart of the pod keeps
-- both.

-- automation - the switch of the rule, on by default (owner, 2026-12-03); switching it off ends a rule in progress.
-- last_output - the relay of the plug at the last reading that answered, to tell its switch-on (false, then true); NULL
-- until the first reading, so a start of the pod is never taken for a switch-on. phase - where the rule is: idle (no
-- television follows the treadmill), waking (the wake is to be sent), switching_input (the input is to be sent until the
-- television takes it), following (the input taken), input_failed (the television did not take the input within the
-- bound - it is switched off all the same). started_at - the switch-on of the plug the rule follows; last_working_at -
-- the last reading that saw the belt work, or the switch-on when none since: the television is switched off at
-- last_working_at + off-after. Both NULL while idle. The times are the local time of the house
CREATE TABLE treadmill_rule
(
    id              SMALLINT PRIMARY KEY CHECK (id = 1),
    automation      BOOLEAN   NOT NULL,
    last_output     BOOLEAN,
    phase           TEXT      NOT NULL CHECK (phase IN ('idle', 'waking', 'switching_input', 'following', 'input_failed')),
    started_at      TIMESTAMP,
    last_working_at TIMESTAMP,
    CHECK ((phase = 'idle') = (started_at IS NULL)),
    CHECK ((started_at IS NULL) = (last_working_at IS NULL))
);

INSERT INTO treadmill_rule (id, automation, last_output, phase, started_at, last_working_at)
VALUES (1, TRUE, NULL, 'idle', NULL, NULL);
