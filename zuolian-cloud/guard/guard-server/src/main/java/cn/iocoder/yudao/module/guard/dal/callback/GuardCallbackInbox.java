package cn.iocoder.yudao.module.guard.dal.callback;

import javax.sql.DataSource;
import java.sql.*;

/** 模块自有的供应商收件箱，不跨模块写表，也不信任回调方传入的 tenant-id。 */
public class GuardCallbackInbox {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GuardCallbackInbox.class);
    private final DataSource dataSource;
    public GuardCallbackInbox(DataSource dataSource) { this.dataSource = dataSource; }
    public boolean save(String key, String kind, String serialNo, String reportId, String payload) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO guard_callback_inbox "
                    + "(event_key,event_kind,serial_no,report_id,payload_json,processing_state,received_at,last_received_at) VALUES (?,?,?,?,?,?,?,?)")) {
                statement.setString(1, key); statement.setString(2, kind); statement.setString(3, serialNo);
                statement.setString(4, reportId); statement.setString(5, payload);
                statement.setString(6, "NOTICE".equals(kind) ? "PENDING_QUERY" : "RECEIVED");
                statement.setTimestamp(7, Timestamp.from(java.time.Instant.now()));
                statement.setTimestamp(8, Timestamp.from(java.time.Instant.now()));
                statement.executeUpdate(); connection.commit();
                LOG.info("Guard callback persisted: kind={}, eventKey={}", kind, key);
                return true;
            } catch (SQLException ex) {
                connection.rollback();
                // MySQL唯一键冲突 / H2测试唯一键冲突。其他SQL异常必须失败，不能伪装成已接收。
                if (ex.getErrorCode() == 1062 || "23505".equals(ex.getSQLState())) {
                    try (PreparedStatement retry = connection.prepareStatement("UPDATE guard_callback_inbox SET "
                            + "delivery_count=delivery_count+1,last_received_at=?,processing_state=CASE WHEN event_kind='NOTICE' "
                            + "AND processing_state IN ('DONE','FAILED') THEN 'PENDING_QUERY' ELSE processing_state END WHERE event_key=?")) {
                        retry.setTimestamp(1, Timestamp.from(java.time.Instant.now())); retry.setString(2, key);
                        if (retry.executeUpdate() != 1) { throw new SQLException("重复事件不存在"); }
                        connection.commit();
                        LOG.info("Guard callback redelivered: kind={}, eventKey={}", kind, key);
                        return false;
                    } catch (SQLException updateFailure) { connection.rollback(); throw updateFailure; }
                }
                throw ex;
            }
        } catch (SQLException ex) {
            LOG.error("Guard callback storage failed: SQLState={}, vendorCode={}", ex.getSQLState(), ex.getErrorCode());
            // 不传播JDBC URL、账户或原始回调内容至外部应答。
            throw new IllegalStateException("回调持久化失败");
        }
    }
}
