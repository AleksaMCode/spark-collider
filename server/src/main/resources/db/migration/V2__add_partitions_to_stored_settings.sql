-- Add partitions to stored settings.
--
-- The number of partitions a beam is split into used to be one setting for the whole server, with
-- a default of 8. It is now part of the settings of each simulation. Simulations stored before
-- that have no such value, which reads as 0 and is not allowed, so they could not be run again.
-- They get the number they were created under.
UPDATE simulation
SET spec = jsonb_set(spec, '{partitions}', '8')
WHERE spec -> 'partitions' IS NULL;
