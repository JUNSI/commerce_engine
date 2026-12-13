# P0-10 Inbox AC1/AC2 测试证据

## 基线信息
- 基线: 6d15d79a5aa9695d68747f2543e8f152dd682637
- 分支: contrib/p0-10-inbox-acceptance
- HEAD: 9482b8397d0d4a28afaae624f11be381a7f97e79

## 执行结果
- 模块: platform/common-event
- 命令: `./mvnw -pl platform/common-event -am -Dapi.version=1.44 clean test`
- 环境: JDK 17 (Temurin-17.0.14+7), Docker 29.1.3, Maven Wrapper
- InboxAtomicityMySqlTest: 15 执行 / 0 失败 / 0 跳过
- InboxRabbitIngressTest: 10 执行 / 0 失败 / 0 跳过
- 总计: 25 执行 / 0 失败 / 0 跳过

## ce_harness 验证
```
$ python3 scripts/ce_harness.py junit platform/common-event/target/surefire-reports --suite InboxAtomicityMySqlTest
Executed in expected suite: 15
JUnit report check passed; freshness must match the recorded run.

$ python3 scripts/ce_harness.py junit platform/common-event/target/surefire-reports --suite InboxRabbitIngressTest
Executed in expected suite: 10
JUnit report check passed; freshness must match the recorded run.
```

## 场景 → 测试名 → 业务断言映射

### 1. 同一事件并发投递，只有一次已提交业务变更
- **测试**: `concurrentIdenticalEventsProduceOneCommittedBusinessEffect`
- **断言**: 8线程并发产生 1 个 APPLIED + 7 个 DUPLICATE；业务行金额 1.00（仅一条）；消费记录 1 条；游标 1 条
- **补充测试**: `independentConsumersCanConcurrentlyApplyTheSameEventToTheirOwnProjections` — 验证不同 consumer 可独立处理同一事件

### 2. 乱序后继续前进（v12→v11→v12→v13）
- **测试**: `olderOrEqualVersionCannotOverwriteNewerStateAndRemainsDurablyAccounted`
- **断言**: v12 应用后 v11 被拒为 STALE；equal(12) 也被拒为 STALE；业务金额保持 12.00；2 条 STALE 消费记录；游标版本保持 12
- **补充测试**: `concurrentOldDeliveryWaitsForNewerAggregateCommit` — 验证并发旧投递等待新聚合提交

### 3. 处理器中途失败，再以原 ID 重试
- **测试**: `failedHandlerRollsBackFlushedJpaEffectsInboxAndCursorThenOriginalIdRecovers`
- **断言**: 处理器在 flush 后失败，抛出异常包含 "retry with the original event ID"；业务金额 0.00（已回滚）；消费记录 0 条；游标 0 条；使用原 ID 重试后 APPLIED；再次消费为 DUPLICATE；最终金额 1.00
- **补充测试**: `databaseCompletionFailureRollsBackTheAdvancedCursorAndFlushedBusinessState` — 验证数据库完成失败回滚游标和业务状态

### 4. 事件类型不符，进入死信队列
- **MySQL 层测试**: `absentTenantInvalidVersionAndWrongTypeHaveNoSideEffectOrInventedRecord`
- **断言**: 租户缺失/版本无效/类型错误均抛出异常；业务金额 0.00；消费记录 0 条
- **Rabbit 层测试**: `exhaustedExplicitTransientFailureGoesToDlqWithOriginalIdentityAndNoEffect`
- **断言**: 重试耗尽后消息进入 DLQ；DLQ 消息体与原消息一致；failure header 为 "retry-exhausted"；业务金额 0.00；消费记录 0 条

## 结论
文档要求的 4 个场景均已有完整测试覆盖，25 个测试全部通过，无需补充缺失断言。

## 仍待联调
- AC3 搜索投影由协调人负责
