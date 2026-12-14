# CE-Core · 主对话交接

[工作单 #5](https://github.com/JUNSI/commerce_engine/issues/5) · [团队](TEAM.md) · [计划](VERSION-S.md) · [检查点](CHECKPOINT.md) · [执行规则](EXECUTION.md)

保留原 Thread、Goal、32 项任务和所有验收条件。四人协作改变责任分配，Version S 仍先交 S0。Core 对整体架构、身份、Commerce 交易、事件可靠性、跨应用验证和集成负责。只有 Core 维护正式台账与总检查点。请在恢复时先核对最新远端和本地 SHA、未提交文件、已有测试及在跑进程。

## 第一次接力

1. 在 [#1](https://github.com/JUNSI/commerce_engine/issues/1) 向 Platform 提供本机单项候选的脱敏差异、已测范围与缺口。Payment 状态测试 `3093aaa`、Inventory 状态测试 `c1b1a63`、旧适配器诊断 `bf85a21` 尚未进入共享基线。必要时只分享已核对的限定文件差异，不把整条候选直接集成。Platform 负责工程修复，原 Order 重复下单失败仍由 Core 处理。
2. 在 [#2](https://github.com/JUNSI/commerce_engine/issues/2) 确认原候选由 Core 集成，先核对 `d6b43a02 → 8b4a2b7c` 两个默认拒绝增量及受影响消费者。分清已覆盖与缺失的 Management 入口，给 Governance 可写文件及起点。不要双方改同一个拦截器、启动测试或迁移清单。
3. 检查 [#3](https://github.com/JUNSI/commerce_engine/issues/3) 与 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 的新 HEAD。#3 只接收 Inbox AC1/2 测试和原报告，#4 由 Governance 审展示语义，Core 复验集成。给 Frontend VS-08 的注册身份、篮行、报价过期、重复提交、原单回读及失败样例；给 Platform 订单金额、货币与支付引用的既有契约。

## 实施顺序与出口

- W1 / VS-02：按 D-10/11 核对 `8d62e9bb → 4a872517 → b469a5e1`，分别看 `c7554361` 与 `93e3d2e0`。先对精确增量、迁移版本、消费者与审核记录，再复跑受影响测试。禁止合入整个备份或演练分支。为旧 HTTP/gRPC 实际调用方确认可信身份，区分下单详情、员工列表和未绑定历史单。不得把 checkout 授权放宽至任意列表。
- VS-03/04：P0-06 合并各领域隔离证据后再关闭 P0-07；P0-10 依赖 09，可独立推进。核验 100 并发同键、异内容冲突、提交后崩溃重放、原订单号 HTTP/gRPC、跨租户拒绝和搜索恢复。区分默认启动与显式启用候选。保留完整 W1/W2。
- VS-05～08：合成身份与主数据、P0-11 拆篮、P0-12 可信报价到唯一订单及 Outbox、原号回读及真实浏览器交易。共享路由、会话、API Client、缓存隔离与真实交易接线归 Core。Frontend 交页面及交互。进入 07/12 核心实现前按原要求提醒切 High。
- VS-16～19、23/24：消费 Payment 事实和已发布的允许动作。验证 UNKNOWN 不触发二次支付、保留输入和原引用、跨应用追踪、恢复重查。组织 S-AC01～12 连续三次完整验收，列出未实联项、W1～W6 与 P0 余项。S 完成不关闭原 Goal。

## 合入检查

按 [EXECUTION](EXECUTION.md) 复核审核人、精确 HEAD、base 到 HEAD 全部引入提交、实际发现的用例和未跑项。在隔离工作副本复验，只有已审范围才能进入 `codex/ce-integration`。合并结果复跑受影响门禁，记录集成 SHA 再正常快进备份到 `dev-juli`。涉及核心交易由 Governance 独立审，事件由 Platform 审。交叉参与过实现则换独立审核人。不能以自己复查代替独立审核。

主对话恢复指令：

```text
保留当前 Goal，按 TEAM.md 的 CE-Core 角色恢复。从 CHECKPOINT.md 顶部、当前任务及 Git 差异继续，先核对 #5 和 #1～4 的待回复项，再执行 W1 与 VS-02 的下一项。按 CORE-HANDOFF.md 给其他角色明确差异、依赖与接口，继续 06、07、10 和 Version S。实际执行、复验、记录并按授权集成，遇阻继续独立任务。
```
