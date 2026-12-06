package cn.iocoder.yudao.module.iot.service.thirdparty;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** [IOT-DEPLOY] modes=integrated,standalone; 共享时间快照纯计算测试，不连接现场设备。 */
class IotThirdPartyCommunicationPolicyTest {
    final long base=Instant.parse("2026-10-30T08:00:00Z").toEpochMilli();
    Map<String,String> task(String state) {return Map.of("status",state,"reportId","R1","startedAt",Instant.ofEpochMilli(base).toString());}
    @Test void exactThresholdsAndFirstSampleWaiting() {
        for(var test:Map.of(0,"waiting",9,"waiting",10,"delayed",29,"delayed",30,"abnormal",59,"abnormal",60,"timeout",900,"timeout").entrySet())
            assertThat(IotThirdPartyCommunicationPolicy.evaluate(task("monitoring"),Map.of(),base+test.getKey()*1000L))
                    .containsEntry("communicationLevel",test.getValue());
    }
    @Test void freshSampleRecoversAndResetsClock() {
        var sample=Map.of("reportId","R1","receivedAt",Instant.ofEpochMilli(base+61000).toString());
        assertThat(IotThirdPartyCommunicationPolicy.evaluate(task("monitoring"),sample,base+62000))
                .containsEntry("communicationLevel","normal").containsEntry("communicationGapSeconds","1");
        assertThat(IotThirdPartyCommunicationPolicy.evaluate(task("monitoring"),sample,base+71000)).containsEntry("communicationLevel","delayed");
    }
    @Test void previousReportCannotResetCurrentTimer() {
        var old=Map.of("reportId","OLD","receivedAt",Instant.ofEpochMilli(base+59000).toString());
        assertThat(IotThirdPartyCommunicationPolicy.evaluate(task("monitoring"),old,base+60000)).containsEntry("communicationLevel","timeout");
    }
    @Test void stopCompleteAndIdleDoNotTimeout() {
        for(String state:List.of("stopped","completed","idle"))
            assertThat(IotThirdPartyCommunicationPolicy.evaluate(task(state),Map.of(),base+999999)).containsEntry("communicationLevel","inactive").doesNotContainKey("communicationGapSeconds");
    }
    @Test void uncertainOrMissingTimeIsNotPretendedNormal() {
        assertThat(IotThirdPartyCommunicationPolicy.evaluate(task("unknown"),Map.of(),base)).containsEntry("communicationLevel","unknown");
        assertThat(IotThirdPartyCommunicationPolicy.evaluate(Map.of("status","monitoring","reportId","R1"),Map.of(),base)).containsEntry("communicationLevel","unknown");
    }
}
