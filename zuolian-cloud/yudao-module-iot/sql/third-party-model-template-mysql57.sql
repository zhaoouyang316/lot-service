-- 三方物模型模板迁移；MySQL 5.7；可重复执行，不修改已有产品/设备归属。
-- 背景：物模型模板原先由「产品分类名」强绑定（分类名必须等于 健康评估垫 / 智能睡测仪），
--      现改为创建产品后在「物模型」页手动点击「同步物模型」选择模板，分类不再决定模板。
-- 字段：iot_product.third_party_model_template 存放 IotThirdPartyModelTemplateEnum 的 name()。
-- 兼容：字段为 NULL 时，后端 modelFor() 回退按产品分类名匹配，已有产品采集不中断。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_product' AND COLUMN_NAME='third_party_model_template')=0,'ALTER TABLE iot_product ADD COLUMN third_party_model_template varchar(50) DEFAULT NULL','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
