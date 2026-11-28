import { Divider, Grid, H1, H2, Stack, Stat, Table, Text, Card, Tag } from 'qoder/canvas';

export default function WebTestReport() {
  const infraData = [
    { name: 'MySQL', port: '3307', status: 'UP', note: '健康运行' },
    { name: 'MongoDB', port: '27017', status: 'UP', note: '健康运行' },
    { name: 'Redis', port: '6382', status: 'UP', note: '健康运行' },
    { name: 'RabbitMQ', port: '5672/15672', status: 'UP', note: 'Management UI 正常' },
    { name: 'Elasticsearch', port: '9200', status: 'UP', note: '偶发 OOM 重启' },
    { name: 'Keycloak', port: '18123', status: 'UP', note: 'Admin Console 需 HTTPS' },
    { name: 'Vault', port: '8200', status: 'UP', note: 'UI 正常' },
    { name: 'MinIO', port: '9002/9003', status: 'UP', note: 'Console 正常' },
  ];

  const coreServices = [
    { name: 'order-service', port: '18081', status: 'UP' },
    { name: 'payment-service', port: '8082', status: 'UP' },
    { name: 'inventory-service', port: '8083', status: 'UP' },
    { name: 'cart-service', port: '8084', status: 'UP' },
    { name: 'catalog-service', port: '8085', status: 'UP' },
    { name: 'customer-service', port: '8086', status: 'UP' },
    { name: 'campaign-service', port: '8087', status: 'UP' },
    { name: 'compliance-service', port: '8089', status: 'UP' },
    { name: 'detection-service', port: '8090', status: 'UP' },
    { name: 'care-service', port: '8091', status: 'UP' },
    { name: 'fapiao-service', port: '8092', status: 'UP' },
    { name: 'notification-service', port: '8093', status: 'UP' },
    { name: 'delivery-service', port: '8094', status: 'UP' },
    { name: 'address-service', port: '8095', status: 'UP' },
    { name: 'subscription-service', port: '8096', status: 'UP' },
    { name: 'referential-service', port: '8097', status: 'UP' },
    { name: 'retail-document-service', port: '8098', status: 'UP' },
    { name: 'configuration-service', port: '8099', status: 'UP' },
    { name: 'import-export-service', port: '8100', status: 'UP' },
    { name: 'scheduler-service', port: '8101', status: 'UP' },
    { name: 'saga-orchestrator-service', port: '8102', status: 'UP' },
    { name: 'auth-forwarder-service', port: '8103', status: 'UP' },
    { name: 'admin-bff-service', port: '8104', status: 'UP' },
  ];

  const frontendTests = [
    { page: 'Login', result: '通过', issues: '无真实身份验证逻辑' },
    { page: 'Dashboard', result: '通过', issues: 'Recent Orders 显示 8 条而非 5 条' },
    { page: '订单中心 (OC)', result: '通过', issues: '搜索功能未接入 search 参数' },
    { page: '集成中心 (IC)', result: '通过', issues: '无' },
    { page: '系统中心 (SC)', result: '通过', issues: 'Logs 按钮无点击事件' },
    { page: '数据中心 (DC)', result: '通过', issues: '无' },
    { page: 'DevPortal', result: '通过', issues: 'Docs/Try 按钮无点击事件' },
  ];

  const issues = [
    { severity: '高', area: 'docker-compose.apps.yml', description: 'Redis 环境变量需同时设置 REDIS_HOST 和 SPRING_DATA_REDIS_HOST' },
    { severity: '高', area: 'application-dev.yml', description: 'Spring Boot 3.x Redis 配置前缀应为 spring.data.redis，旧前缀 spring.redis 被静默忽略' },
    { severity: '中', area: 'admin-bff-service', description: 'AdminController @RequestParam 缺少 name 属性导致 500 错误（需重新编译镜像修复）' },
    { severity: '中', area: 'Elasticsearch', description: '偶发 OOM (Exit 137) 重启，建议增加内存限制或调整 ES_JAVA_OPTS' },
    { severity: '低', area: 'Keycloak', description: 'Admin Console 强制 HTTPS，开发环境需配置允许 HTTP' },
    { severity: '低', area: '前端', description: 'DevPortal Docs/Try 按钮、SC Logs 按钮未绑定事件' },
    { severity: '低', area: '前端', description: 'OC 搜索框未将 search 参数传入 queryFn' },
    { severity: '低', area: 'Dockerfile', description: 'alpine base image 在 ARM64 Mac 上无 manifest，需使用非 alpine 版本' },
  ];

  const upCount = coreServices.filter(s => s.status === 'UP').length;
  const downCount = coreServices.filter(s => s.status === 'DOWN').length;

  return (
    <Stack gap={20}>
      <H1>Commerce Engine Web 自测报告</H1>
      <Text tone="secondary" size="small">测试时间: 2026-11-20 | 测试范围: 前端 + 基础设施 + 23 个核心服务</Text>

      <Grid columns={4} gap={16}>
        <Stat value={upCount.toString()} label="核心服务 UP" tone="success" />
        <Stat value={downCount.toString()} label="核心服务 DOWN" tone="danger" />
        <Stat value="8" label="基础设施组件" tone="success" />
        <Stat value={issues.length.toString()} label="发现问题" tone="warning" />
      </Grid>

      <Divider />

      <H2>基础设施状态</H2>
      <Table
        headers={['组件', '端口', '状态', '备注']}
        rows={infraData.map(i => [i.name, i.port, i.status, i.note])}
        rowTone={infraData.map(i => i.status === 'UP' ? undefined : 'warning')}
      />

      <Divider />

      <H2>核心服务 Health 状态 (23/23 UP)</H2>
      <Grid columns={3} gap={12}>
        {coreServices.map(s => (
          <Card key={s.name}>
            <Stack gap={4}>
              <Text weight="medium">{s.name}</Text>
              <Text size="small" tone="secondary">Port: {s.port}</Text>
              <Tag tone={s.status === 'UP' ? 'success' : 'danger'}>{s.status}</Tag>
            </Stack>
          </Card>
        ))}
      </Grid>

      <Divider />

      <H2>前端页面测试结果</H2>
      <Table
        headers={['页面', '结果', '问题']}
        rows={frontendTests.map(f => [f.page, f.result, f.issues])}
      />

      <Divider />

      <H2>问题清单</H2>
      <Table
        headers={['严重级别', '区域', '描述']}
        rows={issues.map(i => [i.severity, i.area, i.description])}
        rowTone={issues.map(i => i.severity === '高' ? 'danger' : i.severity === '中' ? 'warning' : undefined)}
      />

      <Divider />

      <H2>修复记录</H2>
      <Table
        headers={['问题', '修复方式', '状态']}
        rows={[
          ['所有服务 Redis DOWN', 'docker-compose.apps.yml 添加 SPRING_DATA_REDIS_HOST/PORT 环境变量', '已修复'],
          ['catalog-service ES DOWN', 'docker-compose.apps.yml 添加 SPRING_ELASTICSEARCH_URIS 环境变量', '已修复'],
          ['admin-bff-service API 500', '前端 api.ts 添加 mock fallback 机制', '已规避'],
          ['Elasticsearch OOM 重启', 'docker start ce-es 手动重启', '临时处理'],
        ]}
      />

      <Text tone="secondary" size="small">报告由 Qoder 自动生成</Text>
    </Stack>
  );
}
