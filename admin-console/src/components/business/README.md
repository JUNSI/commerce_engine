# Business Components

业务组件目录，按领域子系统组织。所有新增业务组件应放在对应的子目录下。

## 目录结构

```
business/
├── workspace/          # FE-03: 工作空间与品牌（WorkspaceSelector, WorkspaceOverview, BrandList）
├── capability/         # FE-03: 渠道矩阵与授权（CapabilityMatrix）
├── integration/        # FE-04: 集成全景与连接（IntegrationCard, IntegrationLandscape）
├── policy/             # FE-05: 政策模拟与比较（PolicyInputForm, PolicyResultCard, PolicyComparison）
└── trace/              # FE-06: 交易追踪与时间线（TraceTimeline, TraceOutcomePanel）
```

## 命名规范

- 组件文件：`PascalCase.tsx`
- 类型定义：与组件同名，导出 `interface {ComponentName}Props`
- 测试文件：`{component-name}.component.spec.ts`，放在 `e2e/components/`
- Fixture 文件：`{component-name}.tsx` + `{component-name}.html`，放在 `e2e/fixtures/`

## 依赖规则

- 可依赖 `src/components/ui/` 下的基础 UI 组件
- 可依赖 `src/components/` 下的通用业务组件（MaskedField, DegradedBanner 等）
- 可依赖 `src/tokens/` 下的 design tokens
- 不可依赖其他 `business/` 子目录的组件（避免循环依赖）
