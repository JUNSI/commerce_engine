# Admin Console · Version S 界面交付规范

[总入口](README.md) · [交付计划](VERSION-S.md) · [前端交接与命令](version-s/FRONTEND.md) · [原版](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/admin-console/UX.md)

## 导航与布局

同一套 React + TypeScript 应用。默认英文、完整简体中文。沿用 Vite、React Router、TanStack Query、现有 API Client、i18next、Tailwind、公共 UI 和 Lucide。选择性封装已有 Ant Design 和 React Flow。无需新框架、外部字体服务或独立演示后台。

- Group 导航为 Overview、Maisons、Platform Capabilities、Integration Hub、Platform Operations、Administration。
- Maison 导航为 Overview、Business Operations、Channels & Boutiques、Business Policies、Integration、Operations & Trace、System Governance、Developer Portal。
- S 仅公开已接通的授权入口。渠道、门店在品牌内选择。Group 不默认读取商业详情。技术工具按权限展开，SA 使用最小 Sales Workspace。
- 顶部 56–64px，展示 workspace、环境、市场、语言及身份。侧栏 224–240px 可收起。内容边距 24–32px，表格行高 44–52px，详情抽屉 440–560px。长表单保留可见操作栏。
- 六种模板：Overview、List & Detail、Configuration、Matrix、Simulation & Comparison、Trace & Timeline。列表筛选置顶。简单详情用抽屉，复杂编辑独立页面，重要操作确认。一个配置只有一个主要编辑入口，其他页面展示实际值、来源、版本和跳转。

## 视觉和交互

| 项目 | 建议值 |
|---|---|
| 品牌、主要操作、悬停 | `#142536`、`#234560`、`#19364D` |
| 背景、内容、边线 | `#F5F6F8`、`#FFFFFF`、`#E2E6EB` |
| 正文、次要说明 | `#182330`、`#566574` |
| 成功、风险、严重、信息 | `#167653`、`#98600A`、`#B93838`、`#285FA5` |
| 装饰 | `#B29868` 仅少量使用。状态必须有文字，不仅靠颜色。 |
| 排版 | Inter、PingFang SC、Microsoft YaHei 及系统字体。标题 24–28px，模块 16–18px，表格正文 14px，说明 12–13px。等宽数字、金额右对齐，ID 等宽。 |
| 组件 | 细边线、轻阴影、圆角 6–10px。动效 150–250ms，支持减少动态效果。 |

- 1440px 为设计基准，检查 1366、1280，1024 保证关键操作可达。窄屏允许局部表格横向滚动。键盘完成主要路径，抽屉支持 Escape、焦点返回、保留筛选分页和滚动。以 WCAG 2.2 AA 为设计目标。
- 使用实际 i18n 资源，切换语言不丢输入。金额、币种、日期和时区明确。布局不得依赖字符串长度。表单错误关联字段，禁用说明原因。
- 政策编辑器显示作用域、继承、锁定原因、版本差异。保存草稿、校验、模拟、提交审批、准备、激活、回滚分开。审批与生效是不同状态。
- 提供加载、空、受限、局部不可用、陈旧、版本冲突、待确认、失败、恢复态。显示真实允许动作。模拟数据及外部服务必须明确标识。交易日志默认展示业务原因，技术详情按权限展开。

## 数据与验收

后端提供可信范围、脱敏字段、规则、金额、状态、允许动作及发布结果。禁止接收明文再靠浏览器遮罩承担权限保护。不得用本地身份、硬编码状态、演示脚本或浏览器开关替代业务结果。仅无敏感性的界面偏好可本地保存。

查询按获授权的环境、身份、Tenant、Maison、操作范围隔离。切换时处理未保存编辑、取消或隔离旧请求、清理缓存及选择，迟到响应不可回填。受限直达路由和直接 API 都要验证。模拟和正式决策共用解析逻辑，预览不产生交易副作用。

每包提交精确 SHA、文件和测试名，提供中英文、正常及关键异常态的截图证据。执行构建、契约检查、相关 Playwright 组件及冒烟测试。样本只验展示。真实后端联调另核对权限、跨范围、刷新、失败重试及持久化。交付前不得把 UI Fixture、跳过或零测试报告成端到端通过。
