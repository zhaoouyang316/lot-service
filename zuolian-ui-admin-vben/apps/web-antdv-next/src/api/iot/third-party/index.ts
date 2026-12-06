import { requestClient } from '#/api/request';
export interface ThirdPartyConnection {
  id?: number;
  name: string;
  adapterType: string;
  brokerUri: string;
  username?: string;
  password?: string;
  hasPassword?: boolean;
  // 及时优（jsy）回调验签密钥：明文输入、加密落库、不回显；中物云连接不使用
  callbackSecret?: string;
  hasCallbackSecret?: boolean;
  subscriptionId?: number;
  deviceIds: string;
  status: number;
  remark?: string;
  productId?: number;
  productName?: string;
  connectionState?: string;
  lastMessageTime?: string;
  error?: string;
}
export const listConnections = (name?: string) =>
  requestClient.get<ThirdPartyConnection[]>(
    '/iot/third-party-connection/list',
    { params: { name } },
  );
export const saveConnection = (data: ThirdPartyConnection) =>
  data.id
    ? requestClient.put('/iot/third-party-connection/update', data)
    : requestClient.post('/iot/third-party-connection/create', data);
export const deleteConnection = (id: number) =>
  requestClient.delete('/iot/third-party-connection/delete', {
    params: { id },
  });

export const testConnection = (id: number) =>
  requestClient.post<boolean>('/iot/third-party-connection/test', undefined, {
    params: { id },
    timeout: 15_000,
  });

export interface MonitoringStatus {
  recoveryAction?:
    | 'awaiting-data'
    | 'busy'
    | 'cooldown'
    | 'disabled'
    | 'not-needed'
    | 'stale-context'
    | 'started';
  recoveryAttemptedAt?: string;
  communicationLevel?: string;
  communicationLabel?: string;
  communicationGapSeconds?: string;
  lastTelemetryAt?: string;
  status:
    | 'completed'
    | 'idle'
    | 'monitoring'
    | 'starting'
    | 'stopped'
    | 'stopping'
    | 'unknown';
  reportId?: string;
  updatedAt?: string;
  error?: string;
}
export const getMonitoringStatus = (deviceId: number) =>
  requestClient.get<MonitoringStatus>('/iot/third-party-monitoring/status', {
    params: { deviceId },
  });
export const monitoringCommand = (deviceId: number, action: 'start' | 'stop') =>
  requestClient.post<MonitoringStatus>(
    `/iot/third-party-monitoring/${action}`,
    undefined,
    { params: { deviceId }, timeout: 20_000 },
  );

// ===== 三方设备历史数据（IOT-18：仅 deviceType=3 使用；直连/网关/子设备继续走 /iot/device/property/history-list） =====
/** 单个历史数据点：chart 模式为聚合点（value 是平均值），list 模式为原始记录 */
export interface ThirdPartyHistoryPoint {
  updateTime: number;
  value: null | number | string;
  minValue?: null | number;
  maxValue?: null | number;
  sampleCount?: null | number;
}

export interface ThirdPartyHistoryResult {
  /** 本次是否为聚合结果 */
  aggregated: boolean;
  /** list 模式是否还有下一页；后端按 pageSize+1 探测，不返回总条数 */
  hasMore: boolean;
  /** chart 模式服务端计算出的聚合窗口秒数 */
  intervalSeconds: number;
  list: ThirdPartyHistoryPoint[];
}

export interface ThirdPartyHistoryParams {
  deviceId: number;
  identifier: string;
  mode: 'chart' | 'list';
  pageNo: number;
  pageSize: number;
  times: [string, string];
}

/**
 * 查询三方设备属性历史：chart 走服务端时间窗聚合（保留最高/最低值），list 走原始记录分页。
 * 显式设置超时，避免长时间无响应时页面一直转圈。
 */
export const getThirdPartyHistory = (params: ThirdPartyHistoryParams) =>
  requestClient.get<ThirdPartyHistoryResult>(
    '/iot/device/property/third-party-history',
    { params, timeout: params.mode === 'chart' ? 30_000 : 20_000 },
  );

// Explicit authorized POST only. Views do not call this automatically; deduplicate concurrent manual callers.
const recoveryRequests = new Map<number, Promise<MonitoringStatus>>();
export function ensureMonitoring(deviceId: number): Promise<MonitoringStatus> {
  const pending = recoveryRequests.get(deviceId);
  if (pending) return pending;
  const request = requestClient
    .post<MonitoringStatus>(
      '/iot/third-party-monitoring/ensure-monitoring',
      undefined,
      { params: { deviceId }, timeout: 20_000 },
    )
    .finally(() => recoveryRequests.delete(deviceId));
  recoveryRequests.set(deviceId, request);
  return request;
}
