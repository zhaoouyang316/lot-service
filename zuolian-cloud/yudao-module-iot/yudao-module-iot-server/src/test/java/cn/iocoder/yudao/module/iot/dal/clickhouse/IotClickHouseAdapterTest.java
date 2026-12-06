package cn.iocoder.yudao.module.iot.dal.clickhouse;

import cn.iocoder.yudao.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.framework.clickhouse.ClickHouseJdbc;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IotClickHouseAdapterTest {
    @Test void missingNamedDatasourceCannotTouchMaster() {
        var master=mock(DataSource.class);var dynamic=mock(DynamicRoutingDataSource.class);
        when(dynamic.getDataSources()).thenReturn(Map.of("master",master));
        assertThatThrownBy(()->new ClickHouseJdbc(dynamic)).isInstanceOf(IllegalStateException.class).hasMessageContaining("禁止回落master");
        verifyNoInteractions(master);
    }
    @Test void onlyRealMissingTableCodeIsTreatedAsAbsent() {
        assertThat(ClickHouseJdbc.isMissingTable(new RuntimeException(new SQLException("missing","22000",60)))).isTrue();
        assertThat(ClickHouseJdbc.isMissingTable(new SQLException("query text contains Code: 60","08000",210))).isFalse();
        assertThat(ClickHouseJdbc.isMissingTable(new IllegalStateException("Code: 60"))).isFalse();
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    @Test void sparsePropertiesAreBatchBoundAndIdentifierCollisionsFailBeforeWriting() {
        var client=mock(ClickHouseJdbc.class);var jdbc=mock(JdbcTemplate.class);when(client.template()).thenReturn(jdbc);
        var dao=new IotDevicePropertyClickHouseDAO(client);
        var device=new IotDeviceDO().setId(2L).setProductId(1L);
        var properties=new LinkedHashMap<String,Object>();properties.put("heartRate",77);properties.put("note","quote'\\x");properties.put("missing",null);
        dao.insert(device,properties,1000L,null);
        var sql=ArgumentCaptor.forClass(String.class);ArgumentCaptor<List<Object[]>> rows=ArgumentCaptor.forClass((Class)List.class);
        verify(jdbc).batchUpdate(sql.capture(),rows.capture());
        assertThat(sql.getValue()).doesNotContain("quote");
        assertThat(rows.getValue()).hasSize(2);
        assertThat(rows.getValue().get(0)).containsExactly(1000L,2L,"heart_rate",null,"77");
        assertThat(rows.getValue().get(1)[4]).isEqualTo("\"quote'\\\\x\"");
        clearInvocations(jdbc);
        assertThatThrownBy(()->dao.insert(device,Map.of("fooBar",1,"foo_bar",2),1001L,null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->IotDevicePropertyClickHouseDAO.table(-1L)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    @Test void pageCountsAndRowsUseFinalAndFiltersAreBoundParameters() {
        var client=mock(ClickHouseJdbc.class);var jdbc=mock(JdbcTemplate.class);when(client.template()).thenReturn(jdbc);
        var dao=new IotDeviceMessageClickHouseDAO(client);
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(2L);
        when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenReturn(List.of());
        var request=new IotDeviceMessagePageReqVO().setDeviceId(5L).setIdentifier("x' OR 1=1 --");
        request.setPageNo(2);request.setPageSize(10);
        assertThat(dao.selectPage(request).getTotal()).isEqualTo(2L);
        var sql=ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sql.capture(),eq(Long.class),any(Object[].class));
        assertThat(sql.getValue()).contains(" FINAL WHERE device_id=?").doesNotContain("OR 1=1");
        verify(jdbc).query(contains(" FINAL WHERE device_id=? AND identifier=? ORDER BY ts DESC,id DESC LIMIT ? OFFSET ?"),
                any(RowMapper.class),eq(5L),eq("x' OR 1=1 --"),eq(10),eq(10L));
        clearInvocations(jdbc);
        assertThat(dao.selectListByRequestIdsAndReply(5L,Arrays.asList(null,null),true)).isEmpty();
        assertThat(dao.selectListByRequestIdsAndReply(5L,List.of("a"),null)).isEmpty();
        verifyNoInteractions(jdbc);
    }
}
