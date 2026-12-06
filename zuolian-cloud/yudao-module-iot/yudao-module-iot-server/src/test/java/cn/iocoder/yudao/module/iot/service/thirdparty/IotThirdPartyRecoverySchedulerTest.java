package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyRecoveryRegistry.Ready;

class IotThirdPartyRecoverySchedulerTest {
    IotThirdPartyRecoveryScheduler scheduler;
    IotThirdPartyRecoveryRegistry registry;
    IotDeviceMapper devices;
    IotThirdPartyMonitoringService monitoring;
    ExecutorService workers;
    final List<Runnable> queued=new ArrayList<>();
    final Ready ready=new Ready(2L,5L,31L,"generation","owner",Long.MAX_VALUE);
    @BeforeEach void init() {
        scheduler=spy(new IotThirdPartyRecoveryScheduler());registry=mock(IotThirdPartyRecoveryRegistry.class);
        devices=mock(IotDeviceMapper.class);monitoring=mock(IotThirdPartyMonitoringService.class);workers=mock(ExecutorService.class);
        ReflectionTestUtils.setField(scheduler,"registry",registry);ReflectionTestUtils.setField(scheduler,"devices",devices);
        ReflectionTestUtils.setField(scheduler,"monitoring",monitoring);ReflectionTestUtils.setField(scheduler,"workers",workers);
        ReflectionTestUtils.setField(scheduler,"running",true);
        when(registry.snapshots()).thenReturn(List.of(ready));when(registry.owns(ready)).thenReturn(true);
        when(devices.selectThirdPartyRecoveryBatch(anyLong(),anyLong(),anyInt())).thenReturn(List.of());
        doAnswer(x->{queued.add(x.getArgument(0));return null;}).when(workers).execute(any(Runnable.class));
    }
    IotDeviceDO d(long id) { return new IotDeviceDO().setId(id).setDeviceType(3); }
    void candidate(long id) {
        when(monitoring.status(id)).thenReturn(Map.of("status","monitoring","communicationLevel","timeout","reportId","R"+id));
        when(monitoring.ensureMonitoring(eq(id),eq("R"+id),any(BooleanSupplier.class))).thenReturn(Map.of("recoveryAction","started"));
    }
    @AfterEach void noTenantLeak() { assertThat(TenantContextHolder.getTenantId()).isNull(); }

    @Test void scansWithoutBrowserAndDeduplicatesPendingWorkRestoringTenant() {
        when(devices.selectThirdPartyRecoveryBatch(31L,0,100)).thenReturn(List.of(d(91)));
        candidate(91);scheduler.scanAll();scheduler.scanAll();assertThat(queued).hasSize(1);
        verify(monitoring,never()).ensureMonitoring(anyLong(),anyString(),any(BooleanSupplier.class));
        doAnswer(x->{assertThat(TenantContextHolder.getTenantId()).isEqualTo(2L);return Map.of("recoveryAction","started");})
                .when(monitoring).ensureMonitoring(eq(91L),eq("R91"),any(BooleanSupplier.class));
        queued.remove(0).run();verify(monitoring).ensureMonitoring(eq(91L),eq("R91"),any(BooleanSupplier.class));
    }
    @Test void queuedWorkIsDiscardedAfterLeaseLoss() {
        when(devices.selectThirdPartyRecoveryBatch(31L,0,100)).thenReturn(List.of(d(91)));candidate(91);
        scheduler.scanAll();when(registry.owns(ready)).thenReturn(false);queued.remove(0).run();
        verify(monitoring,never()).ensureMonitoring(anyLong(),anyString(),any(BooleanSupplier.class));
    }
    @Test void skipsHealthyAndNonMonitoringAndContinuesPastBadDevice() {
        when(devices.selectThirdPartyRecoveryBatch(31L,0,100)).thenReturn(List.of(d(1),d(2),d(3),d(4)));
        when(monitoring.status(1L)).thenThrow(new IllegalArgumentException("deleted"));
        when(monitoring.status(2L)).thenReturn(Map.of("status","stopped","communicationLevel","inactive"));
        when(monitoring.status(3L)).thenReturn(Map.of("status","monitoring","communicationLevel","normal"));
        candidate(4);scheduler.scanAll();assertThat(queued).hasSize(1);queued.remove(0).run();
        verify(monitoring).ensureMonitoring(eq(4L),eq("R4"),any(BooleanSupplier.class));
    }
    @Test void visitsAllKeysetBatches() {
        ReflectionTestUtils.setField(scheduler,"batchSize",1);
        when(devices.selectThirdPartyRecoveryBatch(31L,0,1)).thenReturn(List.of(d(1)));
        when(devices.selectThirdPartyRecoveryBatch(31L,1,1)).thenReturn(List.of(d(2)));
        candidate(1);candidate(2);scheduler.scanAll();assertThat(queued).hasSize(2);
        verify(devices).selectThirdPartyRecoveryBatch(31L,2,1);
    }
    @Test void fullQueueDoesNotPoisonInflightOrStopFutureScans() {
        when(devices.selectThirdPartyRecoveryBatch(31L,0,100)).thenReturn(List.of(d(91)));candidate(91);
        doThrow(new RejectedExecutionException()).when(workers).execute(any(Runnable.class));scheduler.scanAll();
        doAnswer(x->{queued.add(x.getArgument(0));return null;}).when(workers).execute(any(Runnable.class));
        scheduler.scanAll();assertThat(queued).hasSize(1);
    }
    @Test void blockedCommandDoesNotBlockScansOrLeakTenantIntoWorkers() throws Exception {
        var actual=scheduler.createWorkers();ReflectionTestUtils.setField(scheduler,"workers",actual);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(devices.selectThirdPartyRecoveryBatch(31L,0,100)).thenReturn(List.of(d(91)));candidate(91);
        doAnswer(x->{
            assertThat(TenantContextHolder.getTenantId()).isEqualTo(2L);
            entered.countDown();
            assertThat(release.await(3,TimeUnit.SECONDS)).isTrue();
            return Map.of("recoveryAction","started");
        }).when(monitoring).ensureMonitoring(eq(91L),eq("R91"),any(BooleanSupplier.class));
        try {
            scheduler.scanAll();assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();
            scheduler.scanAll();verify(registry,times(2)).snapshots();
            assertThat(TenantContextHolder.getTenantId()).isNull();
            release.countDown();
            assertThat(actual.submit(() -> TenantContextHolder.getTenantId()).get(3,TimeUnit.SECONDS)).isNull();
        } finally { release.countDown();actual.shutdownNow();actual.awaitTermination(3,TimeUnit.SECONDS); }
    }
    @Test void lifecycleRegisters30SecondTaskAndReadinessCallbackWithoutBlockingCollector() {
        ReflectionTestUtils.setField(scheduler,"running",false);
        var scans=mock(ScheduledExecutorService.class);
        doReturn(scans).when(scheduler).createScanExecutor();doReturn(workers).when(scheduler).createWorkers();
        scheduler.start();verify(scans).scheduleWithFixedDelay(any(Runnable.class),eq(30L),eq(30L),eq(TimeUnit.SECONDS));
        verify(registry).listen(any());verify(scans).execute(any(Runnable.class));
        verifyNoInteractions(monitoring);scheduler.stop();verify(registry).listen(null);verify(scans).shutdownNow();verify(workers).shutdown();
    }
}
