package cn.iocoder.yudao.module.iot.dal.clickhouse;

import cn.iocoder.yudao.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.*;
import cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import cn.iocoder.yudao.module.iot.framework.clickhouse.ClickHouseJdbc;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Writes only to an explicitly configured, initially empty iot_clickhouse_test_* database. */
@EnabledIfSystemProperty(named="iot.clickhouse.live-test",matches="true")
class IotClickHouseLiveTest {
    @Test void verifies22_8StorageContractsBeforeAndAfterBackgroundMerges() throws Exception {
        String url=Objects.requireNonNull(System.getenv("IOT_CH_TEST_URL"),"缺少IOT_CH_TEST_URL");
        // 先检查URL中的库名，再创建连接；拒绝默认库/业务库。凭证通过环境变量，不拼URL。
        if(!url.matches("jdbc:(clickhouse|ch):(?:(?:http|https)://)?[^/?]+/iot_clickhouse_test_[A-Za-z0-9_]+(?:\\?.*)?")) {
            throw new IllegalArgumentException("实库测试URL必须指定独立iot_clickhouse_test_*数据库");
        }
        var source=new DriverManagerDataSource(url,System.getenv("IOT_CH_TEST_USERNAME"),System.getenv("IOT_CH_TEST_PASSWORD"));
        source.setDriverClassName("com.clickhouse.jdbc.ClickHouseDriver");
        var jdbc=new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT currentDatabase()",String.class)).startsWith("iot_clickhouse_test_");
        assertThat(jdbc.queryForObject("SELECT version()",String.class)).startsWith("22.8.");
        assertThat(jdbc.queryForObject("SELECT count() FROM system.tables WHERE database=currentDatabase()",Long.class)).isZero();
        var routing=new DynamicRoutingDataSource(List.of());routing.addDataSource("clickhouse",source);
        var client=new ClickHouseJdbc(routing);
        var properties=new IotDevicePropertyClickHouseDAO(client);
        var messages=new IotDeviceMessageClickHouseDAO(client);
        long ts=1_700_000_000_000L;
        try {
            properties.initialize();messages.initialize();
            properties.defineProductPropertyTable(1L,List.of(new IotThingModelDO().setIdentifier("heartRate"),new IotThingModelDO().setIdentifier("note")));
            var device=new IotDeviceDO().setId(2L).setProductId(1L);
            properties.insert(device,Map.of("heartRate",70),ts,null);
            properties.insert(device,Map.of("note","中文'\\n"),ts,ts);
            properties.insert(device,Map.of("heartRate",77),ts,null);
            var history=new IotDevicePropertyHistoryListReqVO().setDeviceId(2L).setIdentifier("heartRate")
                    .setTimes(new LocalDateTime[]{LocalDateTime.ofInstant(Instant.ofEpochMilli(ts-1),ZoneId.systemDefault()),
                            LocalDateTime.ofInstant(Instant.ofEpochMilli(ts+1),ZoneId.systemDefault())});
            assertThat(properties.selectHistoryList(1L,history)).singleElement().satisfies(row->assertThat(((Number)row.getValue()).intValue()).isEqualTo(77));
            history.setIdentifier("note");assertThat(properties.selectHistoryList(1L,history)).singleElement().satisfies(row->assertThat(row.getValue()).isEqualTo("中文'\\n"));
            assertThat(properties.selectHistoryList(999L,history)).isEmpty();
            var message=new IotDeviceMessageDO().setId("m1").setTs(ts).setDeviceId(2L).setUpstream(true).setReply(false)
                    .setRequestId("r1").setIdentifier("heartRate").setParams("{\"heartRate\":70}");
            messages.insert(message);messages.insert(message);
            messages.insert(new IotDeviceMessageDO().setId("m2").setTs(ts).setDeviceId(2L).setUpstream(false).setReply(true).setRequestId("r1"));
            assertThat(messages.selectCountByCreateTime(null)).isEqualTo(2L);
            var page=new IotDeviceMessagePageReqVO().setDeviceId(2L);page.setPageNo(1);page.setPageSize(1);
            assertThat(messages.selectPage(page).getTotal()).isEqualTo(2L);
            assertThat(messages.selectPage(page).getList()).singleElement().satisfies(row->assertThat(row.getId()).isEqualTo("m2"));
            assertThat(messages.selectListByRequestIdsAndReply(2L,Arrays.asList("r1",null,"r1"),true)).hasSize(1);
            var count=messages.selectDeviceMessageCountGroupByDate(ts,ts);
            assertThat(count).singleElement().satisfies(row->{assertThat(row.get("upstream_count")).isEqualTo(1L);assertThat(row.get("downstream_count")).isEqualTo(1L);});
            // FINAL正确性不能依赖OPTIMIZE。验证过未合并读后，再验证合并结果一致。
            jdbc.execute("OPTIMIZE TABLE iot_device_message FINAL");
            assertThat(messages.selectCountByCreateTime(null)).isEqualTo(2L);
            properties.deleteProductPropertyTable(1L);properties.deleteProductPropertyTable(1L);
            System.out.println("ClickHouse 22.8 live storage contracts passed; no production database used");
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS iot_product_property_1");
            jdbc.execute("DROP TABLE IF EXISTS iot_device_message");
        }
    }
}
