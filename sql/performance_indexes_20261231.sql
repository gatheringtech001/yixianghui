-- P1-4 高频业务二级索引补齐脚本（100% 幂等：通过 INFORMATION_SCHEMA 判断不存在再创建，可重复执行）
-- 请在生产库备份后、低峰维护窗口执行（建议紧随 sql/commerce_transaction_engines.sql 之后执行）。

DROP PROCEDURE IF EXISTS sp_yxh_add_index_if_absent;
DELIMITER $$
CREATE PROCEDURE sp_yxh_add_index_if_absent(
    IN p_table_name VARCHAR(64),
    IN p_index_name VARCHAR(64),
    IN p_index_columns VARCHAR(255)
)
BEGIN
    DECLARE v_table_exists INT DEFAULT 0;
    DECLARE v_index_exists INT DEFAULT 0;

    SELECT COUNT(1) INTO v_table_exists
    FROM information_schema.tables
    WHERE table_schema = DATABASE()
      AND table_name = p_table_name;

    IF v_table_exists > 0 THEN
        SELECT COUNT(1) INTO v_index_exists
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = p_table_name
          AND index_name = p_index_name;

        IF v_index_exists = 0 THEN
            SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD INDEX `', p_index_name, '` (', p_index_columns, ')');
            PREPARE stmt FROM @ddl;
            EXECUTE stmt;
            DEALLOCATE PREPARE stmt;
        END IF;
    END IF;
END$$
DELIMITER ;

-- 1) 商品订单高频查询索引（我的订单、按单号查单、超时关单与状态筛选）
CALL sp_yxh_add_index_if_absent('app_goods_order', 'idx_goods_order_user_ctime', '`user_id`, `create_time`');
CALL sp_yxh_add_index_if_absent('app_goods_order', 'idx_goods_order_order_no', '`order_no`');
CALL sp_yxh_add_index_if_absent('app_goods_order', 'idx_goods_order_pay_status_ctime', '`pay_status`, `status`, `create_time`');

-- 2) 订单明细与售后表索引
CALL sp_yxh_add_index_if_absent('app_goods_order_detail', 'idx_order_detail_order_id', '`order_id`');
CALL sp_yxh_add_index_if_absent('app_goods_order_after', 'idx_order_after_order_id', '`order_id`');
CALL sp_yxh_add_index_if_absent('app_goods_order_after', 'idx_order_after_status_id', '`status`, `after_id`');

-- 3) 支付与退款流水索引（微信回调查单）
CALL sp_yxh_add_index_if_absent('app_pay_log', 'idx_pay_log_pay_no', '`pay_no`');
CALL sp_yxh_add_index_if_absent('app_pay_log', 'idx_pay_log_order_type', '`order_id`, `order_type`, `status`');
CALL sp_yxh_add_index_if_absent('app_pay_refund_log', 'idx_pay_refund_order_type', '`order_id`, `order_type`, `status`');

-- 4) 活动报名与商品列表索引
CALL sp_yxh_add_index_if_absent('app_activity_order', 'idx_activity_order_user_act', '`user_id`, `activity_id`');
CALL sp_yxh_add_index_if_absent('app_activity_order', 'idx_activity_order_act_status', '`activity_id`, `pay_status`, `status`');
CALL sp_yxh_add_index_if_absent('app_goods', 'idx_app_goods_type_status', '`goods_type`, `status`, `category_id`');
CALL sp_yxh_add_index_if_absent('app_goods_sku', 'idx_app_goods_sku_goods_status', '`goods_id`, `status`');
CALL sp_yxh_add_index_if_absent('app_goods_sku_option', 'idx_app_goods_sku_opt_sku', '`sku_id`');

-- 5) 用户与客户表高频查询索引
CALL sp_yxh_add_index_if_absent('sys_user', 'idx_sys_user_user_name', '`user_name`');
CALL sp_yxh_add_index_if_absent('sys_user', 'idx_sys_user_phonenumber', '`phonenumber`');
CALL sp_yxh_add_index_if_absent('sys_user', 'idx_sys_user_create_time', '`create_time`');
CALL sp_yxh_add_index_if_absent('app_customer', 'idx_app_customer_user_id', '`user_id`');
CALL sp_yxh_add_index_if_absent('app_customer', 'idx_app_customer_sign_time', '`sign_time`');

DROP PROCEDURE IF EXISTS sp_yxh_add_index_if_absent;
