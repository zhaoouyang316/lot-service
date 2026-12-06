package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class IotThirdPartySubscriptionTest {
    IotThirdPartySubscriptionService service;
    IotDeviceMapper devices; IotProductMapper products; IotThirdPartyConnectionMapper mapper;
    IotThirdPartyConnectionService connections; IotRegisteredDeviceRealtime realtime;
    IotDeviceDO device; IotProductDO product; IotThirdPartyConnectionDO config;

    @BeforeEach void setup() {
        service=new IotThirdPartySubscriptionService(); devices=mock(IotDeviceMapper.class);
        products=mock(IotProductMapper.class); mapper=mock(IotThirdPartyConnectionMapper.class);
        connections=mock(IotThirdPartyConnectionService.class); realtime=mock(IotRegisteredDeviceRealtime.class);
        ReflectionTestUtils.setField(service,"devices",devices); ReflectionTestUtils.setField(service,"products",products);
        ReflectionTestUtils.setField(service,"connectionMapper",mapper); ReflectionTestUtils.setField(service,"connections",connections);
        ReflectionTestUtils.setField(service,"registeredRealtime",realtime);
        device=new IotDeviceDO().setId(99L).setProductId(35L).setDeviceType(3).setState(0).setDeviceName("Z4U525050178");device.setTenantId(1L);
        product=new IotProductDO().setId(35L).setDeviceType(3).setStatus(1).setThirdPartyConnectionId(5L);product.setTenantId(1L);
        config=new IotThirdPartyConnectionDO().setId(5L).setAdapterType("zhongwuyun").setStatus(0).setDeviceIds("Z4U524060063");config.setTenantId(1L);
        when(devices.selectById(99L)).thenReturn(device);when(products.selectById(35L)).thenReturn(product);
        when(connections.lock(5L)).thenReturn(config);
        when(mapper.updateById(any(IotThirdPartyConnectionDO.class))).thenAnswer(call->{config.setDeviceIds(((IotThirdPartyConnectionDO)call.getArgument(0)).getDeviceIds());return 1;});
        TenantContextHolder.setTenantId(1L);
    }
    @AfterEach void clear() {TenantContextHolder.clear();}

    @Test void addsToProductsConnectionOnceAndBackfillsInactiveDeviceIdentity() {
        assertThat(service.ensure(99L).state()).isEqualTo("PENDING");
        assertThat(config.getDeviceIds()).isEqualTo("Z4U524060063,Z4U525050178");
        assertThat(service.ensure(99L).updated()).isFalse();
        verify(mapper,times(1)).updateById(any(IotThirdPartyConnectionDO.class));
        verify(devices,atLeastOnce()).updateById(argThat((IotDeviceDO d)->d.getId()==99L && d.getThirdPartyConnectionId()==5L
                && "Z4U525050178".equals(d.getExternalDeviceId()) && d.getState()==null));
        verify(realtime,times(2)).changed();
        assertThat(device.getState()).isZero();
    }
    @Test void respectsUnpublishedProductAndDisabledConnection() {
        product.setStatus(0); config.setStatus(1);
        assertThat(service.ensure(99L).state()).isEqualTo("WAITING_ENABLED");
        assertThat(config.getDeviceIds()).contains("Z4U525050178");
    }
    @Test void otherDeviceTypesAndVendorsKeepOriginalFlow() {
        device.setDeviceType(0);
        assertThat(service.ensure(99L).state()).isEqualTo("SKIPPED");
        verifyNoInteractions(products,connections,mapper,realtime);
        device.setDeviceType(3);config.setAdapterType("jsy");
        assertThat(service.ensure(99L).state()).isEqualTo("SKIPPED");
        verifyNoInteractions(mapper,realtime);
    }
    @Test void tenantBoundaryAndWrongExistingConnectionCannotBeOverwritten() {
        device.setTenantId(2L);
        assertThatThrownBy(()->service.ensure(99L)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(products,connections,mapper,realtime);
        device.setTenantId(1L);device.setThirdPartyConnectionId(8L);
        assertThatThrownBy(()->service.ensure(99L)).hasMessageContaining("来源与产品连接不一致");
        verifyNoInteractions(mapper,realtime);
    }
    @Test void fullListFailsWithoutWritingAndExistingEntryIsStillIdempotent() {
        config.setDeviceIds(IntStream.range(0,100).mapToObj(i->"D"+i).collect(Collectors.joining(",")));
        assertThatThrownBy(()->service.ensure(99L)).hasMessageContaining("最多允许100台");
        verifyNoInteractions(mapper,realtime);
        device.setDeviceName("D99");
        assertThat(service.ensure(99L).updated()).isFalse();
        verifyNoInteractions(mapper);
    }
    @Test void missingConnectionAndInvalidSerialAreExplicitFailures() {
        product.setThirdPartyConnectionId(null);
        assertThatThrownBy(()->service.ensure(99L)).hasMessageContaining("尚未绑定来源连接");
        product.setThirdPartyConnectionId(5L);device.setDeviceName("invalid/device");
        assertThatThrownBy(()->service.ensure(99L)).hasMessageContaining("编号无效");
        verifyNoInteractions(mapper,realtime);
    }
}
