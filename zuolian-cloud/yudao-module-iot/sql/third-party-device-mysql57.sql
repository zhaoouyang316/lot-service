-- 三方设备连接迁移；MySQL 5.7；可重复执行，不修改已有产品/设备归属。
CREATE TABLE IF NOT EXISTS iot_third_party_connection (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 name varchar(100) NOT NULL,
 adapter_type varchar(50) NOT NULL,
 broker_uri varchar(512) NOT NULL,
 username varchar(128) DEFAULT NULL,
 password_encrypted varchar(4096) NOT NULL,
 device_ids text NOT NULL,
 status tinyint NOT NULL DEFAULT 0,
 template_version varchar(50) NOT NULL,
 remark varchar(500) DEFAULT NULL,
 tenant_id bigint NOT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_tenant_status (tenant_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_product' AND COLUMN_NAME='third_party_connection_id')=0,'ALTER TABLE iot_product ADD COLUMN third_party_connection_id bigint DEFAULT NULL','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_device' AND COLUMN_NAME='third_party_connection_id')=0,'ALTER TABLE iot_device ADD COLUMN third_party_connection_id bigint DEFAULT NULL','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_device' AND COLUMN_NAME='external_device_id')=0,'ALTER TABLE iot_device ADD COLUMN external_device_id varchar(128) COLLATE utf8mb4_bin DEFAULT NULL','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_device' AND COLUMN_NAME='active_external_device_id')=0,'ALTER TABLE iot_device ADD COLUMN active_external_device_id varchar(128) COLLATE utf8mb4_bin GENERATED ALWAYS AS (IF(deleted = b''0'', external_device_id, NULL)) STORED','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_product' AND INDEX_NAME='uk_third_party_connection')=0,'ALTER TABLE iot_product ADD UNIQUE KEY uk_third_party_connection (third_party_connection_id)','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_device' AND INDEX_NAME='uk_third_party_external')=0,'ALTER TABLE iot_device ADD UNIQUE KEY uk_third_party_external (third_party_connection_id,active_external_device_id)','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @access_parent=(SELECT parent_id FROM system_menu WHERE component='iot/product/product/index' AND deleted=0 LIMIT 1);
INSERT INTO system_menu (name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show)
 SELECT '三方设备连接','iot:third-party-connection:query',2,35,@access_parent,'third-party','lucide:plug','iot/third-party/index','IotThirdPartyConnection',0,1,1,1
 WHERE @access_parent IS NOT NULL AND NOT EXISTS(SELECT 1 FROM system_menu WHERE permission='iot:third-party-connection:query' AND deleted=0);
SET @connection_menu=(SELECT id FROM system_menu WHERE permission='iot:third-party-connection:query' AND deleted=0 LIMIT 1);
INSERT INTO system_menu (name,permission,type,sort,parent_id,path,status) SELECT '三方连接新增','iot:third-party-connection:create',3,0,@connection_menu,'',0 WHERE @connection_menu IS NOT NULL AND NOT EXISTS(SELECT 1 FROM system_menu WHERE permission='iot:third-party-connection:create' AND deleted=0);
INSERT INTO system_menu (name,permission,type,sort,parent_id,path,status) SELECT '三方连接修改','iot:third-party-connection:update',3,0,@connection_menu,'',0 WHERE @connection_menu IS NOT NULL AND NOT EXISTS(SELECT 1 FROM system_menu WHERE permission='iot:third-party-connection:update' AND deleted=0);
INSERT INTO system_menu (name,permission,type,sort,parent_id,path,status) SELECT '三方连接删除','iot:third-party-connection:delete',3,0,@connection_menu,'',0 WHERE @connection_menu IS NOT NULL AND NOT EXISTS(SELECT 1 FROM system_menu WHERE permission='iot:third-party-connection:delete' AND deleted=0);
INSERT INTO system_dict_data (sort,label,value,dict_type,status,color_type,creator,updater)
 SELECT 3,'三方设备','3','iot_product_device_type',0,'primary','system','system'
 WHERE NOT EXISTS(SELECT 1 FROM system_dict_data WHERE dict_type='iot_product_device_type' AND value='3' AND deleted=0);
