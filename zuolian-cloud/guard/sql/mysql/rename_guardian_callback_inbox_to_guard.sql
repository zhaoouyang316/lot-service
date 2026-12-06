-- Optional ONE-TIME migration only if the old table exists and the new table does not.
-- Back up and verify the selected database first. Do not run for a fresh installation.
RENAME TABLE guardian_callback_inbox TO guard_callback_inbox;
