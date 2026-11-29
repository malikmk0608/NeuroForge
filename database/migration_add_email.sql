USE neuroforge;

SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = 'neuroforge'
      AND TABLE_NAME = 'app_user'
      AND COLUMN_NAME = 'email'
);

SET @migration = IF(
    @column_exists = 0,
    'ALTER TABLE app_user ADD COLUMN email VARCHAR(254) DEFAULT NULL',
    'SELECT ''Email column already exists'' AS message'
);

PREPARE stmt FROM @migration;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;