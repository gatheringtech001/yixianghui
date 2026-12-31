-- Production schema audit: 2026-09-05 (updated 2026-12-31 to cover all MyISAM business tables).
-- MyISAM cannot roll back cross-table @Transactional writes and degrades row locks to table locks.
-- Apply ONLY in a maintenance window after a verified FULL backup, with app writes and scheduled jobs paused.
-- ALTER TABLE implicitly commits; statements are safe to resume by checking information_schema.tables.ENGINE.

-- Core commerce, order, inventory, payment, refund, activity, SKU & membership tables
ALTER TABLE app_goods ENGINE=InnoDB;
ALTER TABLE app_goods_sku ENGINE=InnoDB;
ALTER TABLE app_goods_sku_data ENGINE=InnoDB;
ALTER TABLE app_goods_sku_option ENGINE=InnoDB;
ALTER TABLE app_goods_cart ENGINE=InnoDB;
ALTER TABLE app_goods_category ENGINE=InnoDB;
ALTER TABLE app_goods_category_attr ENGINE=InnoDB;
ALTER TABLE app_goods_collect ENGINE=InnoDB;
ALTER TABLE app_goods_comment ENGINE=InnoDB;
ALTER TABLE app_goods_order_detail ENGINE=InnoDB;
ALTER TABLE app_goods_order_after ENGINE=InnoDB;
ALTER TABLE app_activity ENGINE=InnoDB;
ALTER TABLE app_activity_category ENGINE=InnoDB;
ALTER TABLE app_activity_order ENGINE=InnoDB;
ALTER TABLE app_pay_log ENGINE=InnoDB;
ALTER TABLE app_pay_refund_log ENGINE=InnoDB;
ALTER TABLE app_card ENGINE=InnoDB;
ALTER TABLE app_user_card ENGINE=InnoDB;
ALTER TABLE app_user_gold_log ENGINE=InnoDB;
ALTER TABLE app_user_money_log ENGINE=InnoDB;
ALTER TABLE app_user_score_log ENGINE=InnoDB;
ALTER TABLE app_user_address ENGINE=InnoDB;
ALTER TABLE app_user_bank ENGINE=InnoDB;
ALTER TABLE app_user_cash ENGINE=InnoDB;
ALTER TABLE app_user_charge ENGINE=InnoDB;
ALTER TABLE app_user_inviter ENGINE=InnoDB;
ALTER TABLE app_consultant ENGINE=InnoDB;
ALTER TABLE app_contract ENGINE=InnoDB;
ALTER TABLE app_customer_income ENGINE=InnoDB;
ALTER TABLE app_supplier ENGINE=InnoDB;
ALTER TABLE app_express ENGINE=InnoDB;

-- Content, ads, site & WeChat config tables (HMAC status changes share audit transactions)
ALTER TABLE app_article ENGINE=InnoDB;
ALTER TABLE app_article_category ENGINE=InnoDB;
ALTER TABLE app_ad_content ENGINE=InnoDB;
ALTER TABLE app_ad_position ENGINE=InnoDB;
ALTER TABLE app_area ENGINE=InnoDB;
ALTER TABLE app_config ENGINE=InnoDB;
ALTER TABLE app_single_page ENGINE=InnoDB;
ALTER TABLE app_site_nav ENGINE=InnoDB;
ALTER TABLE app_wxmp_config ENGINE=InnoDB;
ALTER TABLE app_wxmp_msg ENGINE=InnoDB;
ALTER TABLE app_wxmp_msg_log ENGINE=InnoDB;
ALTER TABLE app_wxmp_msg_reply ENGINE=InnoDB;

-- Post-migration verification: should return 0 rows
SELECT table_name, engine
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND engine = 'MyISAM'
ORDER BY table_name;
