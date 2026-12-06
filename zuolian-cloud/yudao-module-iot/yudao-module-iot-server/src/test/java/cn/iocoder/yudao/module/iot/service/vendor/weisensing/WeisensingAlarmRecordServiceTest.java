package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmHandleReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingAlarmRecordMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_ALARM_NOT_EXISTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 维森告警记录 Admin 服务单测（§8.3）：分页透传 + 处理闭环（处理人取登录用户）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class WeisensingAlarmRecordServiceTest {

    private static final Long ALARM_ID = 1024L;

    private WeisensingAlarmRecordMapper alarmRecordMapper;
    private WeisensingAlarmRecordService service;

    @BeforeEach
    void setUp() {
        alarmRecordMapper = Mockito.mock(WeisensingAlarmRecordMapper.class);
        service = new WeisensingAlarmRecordService();
        ReflectionTestUtils.setField(service, "alarmRecordMapper", alarmRecordMapper);
    }

    private static WeisensingAlarmRecordDO pendingAlarm() {
        return WeisensingAlarmRecordDO.builder()
                .id(ALARM_ID).deviceId(5L).alarmType("BED_ABNORMAL").alarmLevel(2)
                .handleStatus(WeisensingAlarmRecordDO.HANDLE_STATUS_NONE)
                .build();
    }

    @Test
    void getAlarmPageDelegatesToMapper() {
        PageResult<WeisensingAlarmRecordDO> expected =
                new PageResult<>(List.of(pendingAlarm()), 1L);
        when(alarmRecordMapper.selectPage(any(WeisensingAlarmPageReqVO.class))).thenReturn(expected);

        PageResult<WeisensingAlarmRecordDO> page = service.getAlarmPage(new WeisensingAlarmPageReqVO());

        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getList().get(0).getId()).isEqualTo(ALARM_ID);
    }

    @Test
    void handleMissingAlarmThrows() {
        when(alarmRecordMapper.selectById(ALARM_ID)).thenReturn(null);

        WeisensingAlarmHandleReqVO reqVO = new WeisensingAlarmHandleReqVO();
        reqVO.setId(ALARM_ID);
        reqVO.setHandleRemark("已回访");

        assertThatThrownBy(() -> service.handleAlarm(reqVO))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(WEISENSING_ALARM_NOT_EXISTS.getCode()));
        verify(alarmRecordMapper, never()).updateById(any(WeisensingAlarmRecordDO.class));
    }

    @Test
    void handleAlarmClosesLoopWithLoginUser() {
        when(alarmRecordMapper.selectById(ALARM_ID)).thenReturn(pendingAlarm());
        WeisensingAlarmHandleReqVO reqVO = new WeisensingAlarmHandleReqVO();
        reqVO.setId(ALARM_ID);
        reqVO.setHandleRemark("已电话回访家属");

        try (var mocked = Mockito.mockStatic(SecurityFrameworkUtils.class)) {
            mocked.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(1L);

            service.handleAlarm(reqVO);
        }

        ArgumentCaptor<WeisensingAlarmRecordDO> captor =
                ArgumentCaptor.forClass(WeisensingAlarmRecordDO.class);
        verify(alarmRecordMapper).updateById(captor.capture());
        WeisensingAlarmRecordDO handled = captor.getValue();
        assertThat(handled.getHandleStatus()).isEqualTo(WeisensingAlarmRecordDO.HANDLE_STATUS_DONE);
        assertThat(handled.getHandler()).isEqualTo("1");
        assertThat(handled.getHandleTime()).isNotNull();
        assertThat(handled.getHandleRemark()).isEqualTo("已电话回访家属");
    }
}
