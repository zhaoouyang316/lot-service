# [IOT-DEPLOY] 及时优（JSY）P1 模拟回调验收脚本（设计稿 §11.1 用例矩阵）。
# 仅用于本地/测试环境模拟供应商推送，不调用真实供应商 API；测试密钥为占位值，非真实凭据。
# 前置：执行 sql/mysql/20261114_iot_jsy.sql；管理端建 jsy 连接（callbackSecret 与本脚本 -Secret 一致）；
#       建产品（deviceType=3 绑连接，模板 JSY_HEALTH_DEVICE）并登记设备 externalDeviceId=-DeviceSn；
#       配置 yudao.iot.jsy.enabled=true 后由用户在 IDEA 重启后端。
# 用法示例：
#   .\jsy_callback_sim.ps1 -ConnectionId 1
#   .\jsy_callback_sim.ps1 -ConnectionId 1 -BaseUrl http://localhost:48081/admin-api -Secret my-test-secret
#   .\jsy_callback_sim.ps1 -ConnectionId 1 -Burst 50   # 并发突发（配合调小 queue-capacity 验证 503）
param(
    [string]$BaseUrl = 'http://localhost:48080/admin-api',
    [Parameter(Mandatory = $true)][long]$ConnectionId,
    [string]$Secret = 'jsy-local-test-secret',
    [string]$DeviceSn = 'TEST001',
    [int]$Burst = 0
)

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$url = "$BaseUrl/iot/jsy/callback/$ConnectionId"

function Get-HmacHex([string]$key, [string]$content) {
    $hmac = New-Object System.Security.Cryptography.HMACSHA256
    $hmac.Key = [Text.Encoding]::UTF8.GetBytes($key)
    $bytes = $hmac.ComputeHash([Text.Encoding]::UTF8.GetBytes($content))
    return ([BitConverter]::ToString($bytes) -replace '-', '').ToLowerInvariant()
}

function Send-JsyEvent {
    param(
        [string]$EventType,
        [string]$Body,
        [string]$EventId = [guid]::NewGuid().ToString('N'),
        [long]$Timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds(),
        [string]$SignatureOverride,
        [switch]$OmitHeaders
    )
    $headers = @{}
    if (-not $OmitHeaders) {
        $sig = if ($SignatureOverride) { $SignatureOverride } else { Get-HmacHex $Secret ($EventId + $Timestamp + $Body) }
        $headers = @{
            'X-JSY-Event-Id'   = $EventId
            'X-JSY-Event-Type' = $EventType
            'X-JSY-Timestamp'  = "$Timestamp"
            'X-JSY-Signature'  = $sig
        }
    }
    try {
        $resp = Invoke-WebRequest -Uri $url -Method Post -ContentType 'application/json; charset=utf-8' `
            -Headers $headers -Body ([Text.Encoding]::UTF8.GetBytes($Body)) -TimeoutSec 15 -UseBasicParsing
        return [pscustomobject]@{ Status = [int]$resp.StatusCode; Body = $resp.Content; EventId = $EventId }
    } catch {
        $r = $_.Exception.Response
        if ($null -eq $r) { throw }
        $code = [int]$r.StatusCode
        $text = ''
        try {
            $stream = $r.GetResponseStream()
            $reader = New-Object IO.StreamReader($stream)
            $text = $reader.ReadToEnd()
        } catch { }
        return [pscustomobject]@{ Status = $code; Body = $text; EventId = $EventId }
    }
}

function New-TrainingBody([string]$sn, [string]$recordId) {
    $now = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
    return (@{
        deviceSn     = $sn
        eventType    = 'TRAINING'
        recordId     = $recordId
        occurredTime = $now
        uploadMethod = 1
        data         = @{
            pressure  = 3
            duration  = 1800
            mode      = 'auto'
            program   = 'P1'
            state     = 'finished'
            startTime = $now
            endTime   = $now
            mobile    = '13800000000'
            userName  = '模拟用户'
        }
    } | ConvertTo-Json -Depth 5 -Compress)
}

function New-BpHrBody([string]$sn, [string]$recordId) {
    $now = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
    return (@{
        deviceSn     = $sn
        eventType    = 'BP_HR'
        recordId     = $recordId
        uploadMethod = 2
        data         = @{
            sbpLeft     = 120
            dbpLeft     = 80
            sbpRight    = 118
            dbpRight    = 78
            heartRate   = 72
            measureTime = $now
            mobile      = '13800000000'
            userName    = '模拟用户'
        }
    } | ConvertTo-Json -Depth 5 -Compress)
}

$run = Get-Date -Format 'yyyyMMddHHmmss'
$results = [Collections.Generic.List[object]]::new()
function Check([string]$name, $result, [int]$expected) {
    $pass = $result.Status -eq $expected
    $results.Add([pscustomobject]@{ Case = $name; Expected = $expected; Actual = $result.Status; Pass = $pass; Detail = $result.Body })
    Write-Host ("[{0}] {1} -> {2} (expect {3}) {4}" -f $(if ($pass) { 'PASS' } else { 'FAIL' }), $name, $result.Status, $expected, $result.Body)
}

Write-Host "== JSY 模拟回调验收 target=$url deviceSn=$DeviceSn =="

# 1. 正常 TRAINING（200；TD 属性可查；原文归档 mobile 已脱敏）
$trainingId = [guid]::NewGuid().ToString('N')
$r1 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody $DeviceSn "TR-$run") -EventId $trainingId
Check '正常 TRAINING' $r1 200

# 2. 正常 BP_HR（200；TD 可查 sbpLeft/dbpLeft/sbpRight/dbpRight/heartRate）
$r2 = Send-JsyEvent -EventType 'BP_HR' -Body (New-BpHrBody $DeviceSn "BP-$run")
Check '正常 BP_HR' $r2 200

# 3. eventId 重复（200 duplicate；TD 不重复入库）
$r3 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody $DeviceSn "TR-$run") -EventId $trainingId
Check 'eventId 重复' $r3 200

# 4. 签名错误（401；不入库）
$r4 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody $DeviceSn "BAD-$run") -SignatureOverride ('0' * 64)
Check '签名错误' $r4 401

# 5. 时间戳过期（401）
$oldTs = [DateTimeOffset]::UtcNow.AddMinutes(-10).ToUnixTimeMilliseconds()
$r5 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody $DeviceSn "OLD-$run") -Timestamp $oldTs
Check '时间戳过期' $r5 401

# 6. 未登记 SN（200；处理链丢弃计数+1；不入库）
$r6 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody 'UNKNOWN-SN-999' "UNK-$run")
Check '未登记 SN' $r6 200

# 7. 缺请求头（400）
$r7 = Send-JsyEvent -EventType 'TRAINING' -Body (New-TrainingBody $DeviceSn "NOHDR-$run") -OmitHeaders
Check '缺请求头' $r7 400

# 8. 不支持的 eventType（400）
$r8 = Send-JsyEvent -EventType 'SLEEP' -Body (New-TrainingBody $DeviceSn "SLEEP-$run")
Check '不支持 eventType' $r8 400

# 9. 队列满（可选）：突发并发；如需稳定复现 503，临时配置
#    yudao.iot.jsy.callback.queue-capacity=1 / workers=1 并重启，再 -Burst 20。
if ($Burst -gt 0) {
    Write-Host "== 突发并发 $Burst 条（观察是否出现 503） =="
    $jobs = 1..$Burst | ForEach-Object {
        $i = $_
        Start-Job -ScriptBlock {
            param($u, $s, $sn, $idx)
            $eid = [guid]::NewGuid().ToString('N')
            $ts = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
            $body = @{ deviceSn = $sn; eventType = 'TRAINING'; recordId = "BURST-$idx"; uploadMethod = 1; data = @{ pressure = 1; duration = 60 } } | ConvertTo-Json -Depth 5 -Compress
            $hmac = New-Object System.Security.Cryptography.HMACSHA256
            $hmac.Key = [Text.Encoding]::UTF8.GetBytes($s)
            $sig = ([BitConverter]::ToString($hmac.ComputeHash([Text.Encoding]::UTF8.GetBytes($eid + $ts + $body))) -replace '-', '').ToLowerInvariant()
            try {
                $resp = Invoke-WebRequest -Uri $u -Method Post -ContentType 'application/json; charset=utf-8' `
                    -Headers @{ 'X-JSY-Event-Id' = $eid; 'X-JSY-Event-Type' = 'TRAINING'; 'X-JSY-Timestamp' = "$ts"; 'X-JSY-Signature' = $sig } `
                    -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 15 -UseBasicParsing
                [int]$resp.StatusCode
            } catch {
                if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { -1 }
            }
        } -ArgumentList $url, $Secret, $DeviceSn, $i
    }
    $codes = $jobs | Wait-Job | Receive-Job
    $jobs | Remove-Job
    $codes | Group-Object | ForEach-Object { Write-Host ("  HTTP {0} x {1}" -f $_.Name, $_.Count) }
}

Write-Host ''
Write-Host '== 汇总 =='
$results | Format-Table -AutoSize
$failed = @($results | Where-Object { -not $_.Pass }).Count
Write-Host ("通过 {0}/{1}；TD 入库/脱敏归档/实时 EMQX/管理端展示请按设计稿 §11.1 人工核对。" -f ($results.Count - $failed), $results.Count)
if ($failed -gt 0) { exit 1 }