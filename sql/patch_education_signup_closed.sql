-- Apply before releasing the backend. Existing undated courses remain open.
SET @education_signup_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE()
              AND table_name = 'app_goods_education_ext'
              AND column_name = 'signup_closed'),
    'SELECT 1',
    'ALTER TABLE app_goods_education_ext ADD COLUMN signup_closed tinyint(1) NOT NULL DEFAULT 0 COMMENT ''报名是否已结束（未设置截止日的课程）'''
);
PREPARE education_signup_stmt FROM @education_signup_ddl;
EXECUTE education_signup_stmt;
DEALLOCATE PREPARE education_signup_stmt;
