-- Select the existing contribution schema first. No writes or migrations.
-- Run before upgrade with 0.12.1 and repeat after both backends start.
SELECT DATABASE() AS current_database, VERSION() AS mysql_version;
SELECT installed_rank, version, description, success
FROM flyway_schema_history WHERE version IS NOT NULL
ORDER BY installed_rank DESC LIMIT 3;
SELECT COUNT(*) AS account_count, COALESCE(SUM(balance),0) AS total_balance,
       COALESCE(SUM(total_income),0) AS historical_income
FROM contribution_account;
SELECT table_name FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('raid_profile','raid_stock','raid_run','raid_order')
ORDER BY table_name;
SELECT node_id, build_id, schema_level, main_node, registered_at
FROM contribution_node_build ORDER BY registered_at DESC;
