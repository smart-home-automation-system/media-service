-- The plug of the treadmill after its television (HAS-584): once the rule switched the television off - or found it off
-- already - the next pass switches the plug of the treadmill off, while its belt certainly stands. A phase of its own
-- between the two commands: switching_plug_off (the television is off, the plug is to be switched off). It keeps
-- started_at and last_working_at like every phase but idle.
ALTER TABLE treadmill_rule
    DROP CONSTRAINT treadmill_rule_phase_check;

ALTER TABLE treadmill_rule
    ADD CONSTRAINT treadmill_rule_phase_check
        CHECK (phase IN ('idle', 'waking', 'switching_input', 'following', 'input_failed', 'switching_plug_off'));
