package cn.iocoder.yudao.module.guard.service.voip;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [IOT-DEPLOY] VOIP 三表状态机/幂等/兜底单测：H2(MySQL 模式) + 纯 JDBC，无 Spring 上下文、
 * 无真实凭据/设备（IOT-17 测试证据；独立模式同套表结构）。
 * DDL 与 sql/mysql/20261123_guard_voip.sql 语义镜像（H2 语法重写唯一键，MySQL 方言差异不影响被测 SQL）。
 */
class GuardVoipRepositoryFlowTest {
    private JdbcTemplate db;
    private GuardVoipRepository repo;

    @BeforeEach
    void setup() {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:voip" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        db = new JdbcTemplate(source);
        db.execute("CREATE TABLE guard_voip_device (id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, hub_device_id BIGINT NOT NULL, device_name VARCHAR(64) NOT NULL, sn VARCHAR(64) NOT NULL, model_id VARCHAR(32) NOT NULL, register_status TINYINT NOT NULL DEFAULT 0, register_time DATETIME(3) NULL, last_error VARCHAR(256) NULL, create_time DATETIME(3) NOT NULL, update_time DATETIME(3) NOT NULL, UNIQUE(tenant_id, hub_device_id))");
        db.execute("CREATE TABLE guard_voip_auth (id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, member_id BIGINT NOT NULL, hub_device_id BIGINT NOT NULL, auth_status TINYINT NOT NULL DEFAULT 0, auth_time DATETIME(3) NULL, cancel_time DATETIME(3) NULL, create_time DATETIME(3) NOT NULL, update_time DATETIME(3) NOT NULL, UNIQUE(tenant_id, member_id, hub_device_id))");
        db.execute("CREATE TABLE guard_voip_call (id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, call_id VARCHAR(32) NOT NULL, member_id BIGINT NOT NULL, hub_device_id BIGINT NOT NULL, direction TINYINT NOT NULL, media_type TINYINT NOT NULL, status TINYINT NOT NULL DEFAULT 10, start_time DATETIME(3) NOT NULL, connect_time DATETIME(3) NULL, end_time DATETIME(3) NULL, end_reason TINYINT NULL, member_report_time DATETIME(3) NULL, device_report_time DATETIME(3) NULL, create_time DATETIME(3) NOT NULL, update_time DATETIME(3) NOT NULL, UNIQUE(tenant_id, call_id))");
        db.execute("CREATE TABLE guard_device_subject (subject_id VARCHAR(32) PRIMARY KEY, tenant_id BIGINT NOT NULL, name VARCHAR(64), owner_member_id BIGINT, hub_device_id BIGINT)");
        db.execute("CREATE TABLE guard_subject_member (tenant_id BIGINT NOT NULL, subject_id VARCHAR(32) NOT NULL, member_id BIGINT NOT NULL, enabled TINYINT, PRIMARY KEY(tenant_id, subject_id, member_id))");
        repo = new GuardVoipRepository(source);
    }

    @Test
    void callStateMachineAdvancesAndTerminalEventsAreIdempotent() {
        String callId = repo.createCall(1L, 100L, 94L, 1, 1);
        assertThat(status(callId)).isEqualTo(10);

        // 10 呼叫中 → 20 已接通（写 connect_time）
        Map<String, Object> answered = repo.applyEvent(1L, callId, "ANSWERED");
        assertThat(answered.get("status")).isEqualTo(20);
        assertThat(answered.get("connect_time")).isNotNull();
        assertThat(repo.activeCall(1L, 100L, 94L).get("call_id")).isEqualTo(callId);

        // 20 → 30 已结束（reason=1 挂断）
        Map<String, Object> hungUp = repo.applyEvent(1L, callId, "HANGUP");
        assertThat(hungUp.get("status")).isEqualTo(30);
        assertThat(hungUp.get("end_reason")).isEqualTo(1);
        assertThat(hungUp.get("end_time")).isNotNull();
        assertThat(repo.activeCall(1L, 100L, 94L)).isNull();

        // 终态后一切事件幂等忽略：状态/时间不变
        Map<String, Object> replay = repo.applyEvent(1L, callId, "ANSWERED");
        assertThat(replay.get("status")).isEqualTo(30);
        assertThat(replay.get("connect_time")).isEqualTo(hungUp.get("connect_time"));

        // 对端 REPORT 延迟到达也不复活通话（touch 只更新对账时间）
        repo.touchDeviceReport(1L, callId);
        assertThat(status(callId)).isEqualTo(30);
        assertThat(repo.call(1L, callId).get("device_report_time")).isNotNull();
    }

    @Test
    void preConnectEventsResolveAndCannotBeReplayedFromWrongState() {
        // 拒接：10 → 50
        String rejected = repo.createCall(1L, 100L, 94L, 2, 1);
        assertThat(repo.applyEvent(1L, rejected, "REJECTED").get("status")).isEqualTo(50);
        // 已拒接后再报接听：幂等忽略，仍 50
        assertThat(repo.applyEvent(1L, rejected, "ANSWERED").get("status")).isEqualTo(50);

        // 取消：10 → 60；挂断在 10（未接通）也闭合为 30
        String cancelled = repo.createCall(1L, 100L, 94L, 1, 1);
        assertThat(repo.applyEvent(1L, cancelled, "CANCELLED").get("status")).isEqualTo(60);
        String hungBeforeConnect = repo.createCall(1L, 100L, 94L, 1, 1);
        assertThat(repo.applyEvent(1L, hungBeforeConnect, "HANGUP").get("status")).isEqualTo(30);

        // 未知事件显式报错（不静默吞）
        assertThatThrownBy(() -> repo.applyEvent(1L, cancelled, "WHATEVER"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sweepNoAnswerClosesOnlyStaleRingingCalls() {
        String stale = repo.createCall(1L, 100L, 94L, 1, 1);
        String fresh = repo.createCall(1L, 101L, 94L, 2, 1);
        db.update("UPDATE guard_voip_call SET start_time = TIMESTAMPADD(SECOND, -120, CURRENT_TIMESTAMP) WHERE call_id = ?", stale);

        int closed = repo.sweepNoAnswer(60);
        assertThat(closed).isEqualTo(1);
        Map<String, Object> row = repo.call(1L, stale);
        assertThat(row.get("status")).isEqualTo(40);
        assertThat(row.get("end_reason")).isEqualTo(4);
        assertThat(row.get("end_time")).isNotNull();
        // 新呼叫不受影响；已接通通话不会被兜底闭合
        assertThat(status(fresh)).isEqualTo(10);
        db.update("UPDATE guard_voip_call SET status = 20 WHERE call_id = ?", fresh);
        assertThat(repo.sweepNoAnswer(60)).isEqualTo(0);
        assertThat(status(fresh)).isEqualTo(20);
        // 幂等：再扫一遍无新增
        assertThat(repo.sweepNoAnswer(60)).isEqualTo(0);
    }

    @Test
    void deviceRegisterIsUpsertIdempotentAndStatusTransitions() {
        assertThat(repo.upsertDevice(1L, 94L, "XXSH-A", "model-1")).isTrue();
        assertThat(repo.upsertDevice(1L, 94L, "XXSH-A", "model-1")).isFalse(); // uk 幂等
        assertThat(repo.upsertDevice(2L, 94L, "XXSH-A", "model-1")).isTrue(); // 租户隔离

        repo.registerFail(1L, 94L, "wecooper 未配置");
        Map<String, Object> failed = repo.device(1L, 94L);
        assertThat(failed.get("register_status")).isEqualTo(2);
        assertThat((String) failed.get("last_error")).contains("wecooper");

        repo.registerSuccess(1L, 94L);
        assertThat(repo.device(1L, 94L).get("register_status")).isEqualTo(1);
        assertThat(repo.device(1L, 94L).get("last_error")).isNull();
        repo.registerFail(1L, 94L, "不应覆盖成功态"); // 已注册不回落
        assertThat(repo.device(1L, 94L).get("register_status")).isEqualTo(1);

        assertThat(repo.deviceCount(1L, 1, null)).isEqualTo(1);
        // 租户隔离：租户 1 分页只见自己的行，租户 2 的待注册行不串
        assertThat(repo.devicePage(1L, 1, 10, null, null)).hasSize(1);
        assertThat(repo.devicePage(1L, 1, 10, null, null).get(0).get("tenant_id")).isEqualTo(1L);
        assertThat(repo.devicePage(2L, 1, 10, null, null)).hasSize(1);
        assertThat(repo.devicePage(2L, 1, 10, 0, null)).hasSize(1); // 租户 2 是待注册态
    }

    @Test
    void authUpsertTogglesAndPages() {
        repo.saveAuth(1L, 100L, 94L, true);
        repo.saveAuth(1L, 100L, 94L, false); // ON DUPLICATE KEY 更新同一行
        assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_voip_auth", Integer.class)).isEqualTo(1);
        Map<String, Object> row = repo.auth(1L, 100L, 94L);
        assertThat(row.get("auth_status")).isEqualTo(0);
        assertThat(row.get("cancel_time")).isNotNull();
        assertThat(repo.auth(1L, 999L, 94L)).isNull(); // 未知授权（未上报）返回 null → 预检放行
    }

    @Test
    void memberHubsUnionsOwnerAndGrantedMembersWithHubOnly() {
        db.update("INSERT INTO guard_device_subject (subject_id, tenant_id, name, owner_member_id, hub_device_id) VALUES ('s1', 1, '爸爸', 100, 94), ('s2', 1, '妈妈', 200, 95), ('s3', 1, '无主控', 300, NULL)");
        db.update("INSERT INTO guard_subject_member (tenant_id, subject_id, member_id, enabled) VALUES (1, 's1', 201, 1), (1, 's1', 202, 0)");

        var hubs = repo.memberHubs(1L, 100L); // owner
        assertThat(hubs).extracting(x -> ((Number) x.get("hub_device_id")).longValue()).containsExactly(94L);
        var granted = repo.memberHubs(1L, 201L); // 启用授权成员
        assertThat(granted).extracting(x -> ((Number) x.get("hub_device_id")).longValue()).containsExactly(94L);
        assertThat(repo.memberHubs(1L, 202L)).isEmpty(); // 停用授权不算
        assertThat(repo.memberHubs(1L, 999L)).isEmpty();
    }

    private Object status(String callId) {
        return repo.call(1L, callId).get("status");
    }
}
