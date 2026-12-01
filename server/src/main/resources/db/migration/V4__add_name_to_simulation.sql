-- A name for a simulation, which whoever created it may give it and may change later. A
-- simulation need not have one: those created before this have none, and stay that way.
-- A name is kept without the spaces around it, so one that is given is never empty.
ALTER TABLE simulation
    ADD COLUMN name TEXT CHECK (char_length(name) BETWEEN 1 AND 100);
