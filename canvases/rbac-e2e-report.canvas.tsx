import { Divider, Grid, H1, H2, Stack, Stat, Table, Text, Card, Tag } from 'qoder/canvas';

export default function RbacE2eReport() {
  const roles = [
    { name: 'ops', label: 'Operator', menus: 1, submenus: 5 },
    { name: 'ops_lead', label: 'Ops Lead', menus: 2, submenus: 5 },
    { name: 'cs', label: 'Customer Service', menus: 1, submenus: 3 },
    { name: 'cs_ext', label: 'CS External', menus: 1, submenus: 3 },
    { name: 'fin', label: 'Finance', menus: 1, submenus: 3 },
    { name: 'ecom_mgr', label: 'E-com Manager', menus: 2, submenus: 4 },
    { name: 'risk_rev', label: 'Risk Reviewer', menus: 1, submenus: 2 },
    { name: 'integrator', label: 'Integrator', menus: 3, submenus: 1 },
    { name: 'sys_admin', label: 'System Admin', menus: 5, submenus: 9 },
    { name: 'security', label: 'Security', menus: 0, submenus: 0 },
    { name: 'auditor', label: 'Auditor', menus: 4, submenus: 8 },
  ];

  const menuMatrix = [
    ['Role', 'Order Center (OC)', 'Integration Center (IC)', 'System Center (SC)', 'Data Center (DC)', 'DevPortal'],
    ['ops', 'Y', 'N', 'N', 'N', 'N'],
    ['ops_lead', 'Y', 'N', 'N', 'Y', 'N'],
    ['cs', 'Y', 'N', 'N', 'N', 'N'],
    ['cs_ext', 'Y', 'N', 'N', 'N', 'N'],
    ['fin', 'Y', 'N', 'N', 'N', 'N'],
    ['ecom_mgr', 'Y', 'N', 'N', 'Y', 'N'],
    ['risk_rev', 'Y', 'N', 'N', 'N', 'N'],
    ['integrator', 'N', 'Y', 'Y', 'N', 'Y'],
    ['sys_admin', 'Y', 'Y', 'Y', 'Y', 'Y'],
    ['security', 'N', 'N', 'N', 'N', 'N'],
    ['auditor', 'Y', 'Y', 'Y', 'Y', 'N'],
  ];

  const testFiles = [
    { file: 'auth.setup.ts', cases: 11, desc: '11 角色登录 + MFA' },
    { file: 'role-permissions.spec.ts', cases: 134, desc: '菜单/子菜单权限矩阵' },
    { file: 'masked-field.spec.ts', cases: 1, desc: '客户页脱敏数据渲染' },
    { file: 'approval-chain.spec.ts', cases: 1, desc: '审批页面加载' },
  ];

  const components = [
    { name: 'ActionButton', status: '新增', desc: '四态按钮（正常/禁用/冲突/加载）' },
    { name: 'EmptyState', status: '新增', desc: '四语义空态（空数据/无权限/加载中/错误）' },
    { name: 'ApprovalChainViewer', status: '新增', desc: '审批链可视化（SoD 灰显/倒计时）' },
    { name: 'MaskedField', status: '已有', desc: '敏感字段脱敏（确认弹窗/5min 倒计时）' },
    { name: 'AppMenu', status: '已有', desc: '动态权限过滤菜单 + RoleBadge' },
  ];

  return (
    <Stack gap={20}>
      <H1>RBAC 角色权限 E2E 自动化测试报告</H1>
      <Text tone="secondary" size="small">
        测试时间: 2026-11-23 | 测试框架: Playwright | 浏览器: Chromium | 前端: admin-console
      </Text>

      <Grid columns={4} gap={16}>
        <Stat value="147" label="总用例数" tone="success" />
        <Stat value="147" label="通过" tone="success" />
        <Stat value="0" label="失败" tone="success" />
        <Stat value="11" label="覆盖角色" />
      </Grid>

      <Divider />

      <H2>测试文件清单</H2>
      <Table
        headers={['测试文件', '用例数', '说明']}
        rows={testFiles.map(t => [t.file, t.cases.toString(), t.desc])}
      />

      <Divider />

      <H2>角色权限矩阵 — 菜单组</H2>
      <Table
        headers={menuMatrix[0]}
        rows={menuMatrix.slice(1)}
        rowTone={menuMatrix.slice(1).map(() => undefined)}
      />
      <Text tone="secondary" size="small">Y = 可见, N = 隐藏（三级隐藏策略）</Text>

      <Divider />

      <H2>角色菜单统计</H2>
      <Grid columns={4} gap={12}>
        {roles.map(r => (
          <Card key={r.name}>
            <Stack gap={4}>
              <Text weight="medium">{r.label}</Text>
              <Text size="small" tone="secondary">{r.name}</Text>
              <Grid columns={2} gap={8}>
                <Tag tone="primary">{r.menus} 菜单</Tag>
                <Tag tone="secondary">{r.submenus} 子菜单</Tag>
              </Grid>
            </Stack>
          </Card>
        ))}
      </Grid>

      <Divider />

      <H2>前端深化组件</H2>
      <Table
        headers={['组件', '状态', '说明']}
        rows={components.map(c => [c.name, c.status, c.desc])}
        rowTone={components.map(c => c.status === '新增' ? 'primary' : undefined)}
      />

      <Divider />

      <H2>关键验证点</H2>
      <Table
        headers={['验证项', '结果', '备注']}
        rows={[
          ['11 角色独立登录', '通过', 'ops/ops_lead/cs/cs_ext/fin/ecom_mgr/risk_rev/integrator/sys_admin/security/auditor'],
          ['MFA 弹窗（sys_admin/security）', '通过', '输入 6 位验证码后跳转 Dashboard'],
          ['role badge 渲染', '通过', '每个角色登录后左上角显示对应角色标签'],
          ['菜单三级隐藏', '通过', '无权限菜单组/子菜单不渲染'],
          ['Dashboard 页面加载', '通过', '11 角色全部正常加载'],
          ['客户页脱敏数据', '通过', 'phone/email 显示为 *** 掩码'],
          ['审批页面加载', '通过', 'ops_lead 可访问 Approval Tickets'],
          ['SPA 路由 fallback', '通过', '/login /dashboard /oc/customers 均 200'],
        ]}
      />

      <Text tone="secondary" size="small">报告由 Qoder 自动生成 | Playwright v1.49 | 147/147 通过</Text>
    </Stack>
  );
}
