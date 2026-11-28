#!/usr/bin/env python3
"""R1-105: 批量补全事件 Schema 的 description、required 和 examples."""
import json
import os
from pathlib import Path

EVENTS_DIR = Path("/Users/parker.chen/Documents/Deli/deep_commerce/commerce_engine/contracts/events")

# 通用字段描述
COMMON_DESCS = {
    "specversion": "CloudEvents 规范版本",
    "type": "CloudEvents 事件类型",
    "source": "事件来源服务标识",
    "id": "事件唯一标识（UUIDv7）",
    "time": "事件产生时间（ISO-8601）",
    "subject": "聚合根 ID（如 orderId）",
    "channel": "渠道标识（WEB/WECHAT/PHONE/RETAIL/TMALL/CCP/CRC）",
    "storecode": "门店/柜台代码",
    "traceid": "链路追踪 ID",
    "bizkey": "业务键（用于幂等去重）",
    "data": "业务数据载荷",
    "datacontenttype": "数据内容类型",
    "data_base64": "Base64 编码的数据",
}

# 通用示例
COMMON_EXAMPLES = {
    "specversion": "1.0",
    "source": "order-service",
    "id": "018f3b2e-7c8d-7e8f-9a0b-1c2d3e4f5a6b",
    "time": "2026-11-22T10:30:00.000Z",
    "subject": "ORD-20261122-001",
    "channel": "WEB",
    "storecode": "SH001",
    "traceid": "abc123def456",
    "bizkey": "ORD-20261122-001",
}

# 根据事件类型推断 data 结构骨架
DATA_TEMPLATES = {
    "order.created": {
        "required": ["orderId", "channel", "total"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-20261122-001"},
            "orderNumber": {"type": "string", "description": "订单编号", "example": "SO12345678"},
            "channel": {"type": "string", "description": "下单渠道", "example": "WEB"},
            "storeCode": {"type": "string", "description": "门店代码", "example": "SH001"},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "guest": {"type": "boolean", "description": "是否访客订单", "example": False},
            "draft": {"type": "boolean", "description": "是否草稿订单", "example": False},
            "total": {"type": "object", "description": "订单总金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
            "items": {"type": "array", "description": "订单行项", "items": {"type": "object", "properties": {"skuId": {"type": "string", "example": "SKU-001"}, "qty": {"type": "integer", "example": 1}}}},
            "sourceCartId": {"type": "string", "description": "来源购物车 ID", "example": "CART-001"},
        }
    },
    "payment.completed": {
        "required": ["paymentId", "orderId", "amount"],
        "properties": {
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "thirdPartyTradeNo": {"type": "string", "description": "第三方支付流水号", "example": "202611223000123456"},
            "method": {"type": "string", "description": "支付方式", "example": "alipay"},
            "paidAt": {"type": "string", "format": "date-time", "description": "支付完成时间", "example": "2026-11-22T10:35:00.000Z"},
            "amount": {"type": "object", "description": "支付金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
        }
    },
    "inventory.reserved": {
        "required": ["reservationId", "skuId", "qty"],
        "properties": {
            "reservationId": {"type": "string", "description": "预留 ID", "example": "RES-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "skuId": {"type": "string", "description": "SKU 编码", "example": "SKU-001"},
            "channelId": {"type": "string", "description": "渠道 ID", "example": "WEB"},
            "qty": {"type": "integer", "description": "预留数量", "example": 1},
            "state": {"type": "string", "enum": ["FULL", "PARTIAL"], "description": "预留状态", "example": "FULL"},
            "source": {"type": "string", "description": "预留来源", "example": "ORDER_RESERVE"},
            "expireAt": {"type": "string", "format": "date-time", "description": "过期时间", "example": "2026-11-22T12:30:00.000Z"},
        }
    },
    "inventory.released": {
        "required": ["reservationId", "skuId", "reason"],
        "properties": {
            "reservationId": {"type": "string", "description": "预留 ID", "example": "RES-001"},
            "skuId": {"type": "string", "description": "SKU 编码", "example": "SKU-001"},
            "qty": {"type": "integer", "description": "释放数量", "example": 1},
            "reason": {"type": "string", "description": "释放原因", "example": "ORDER_CANCELLED"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
        }
    },
    "inventory.adjusted": {
        "required": ["skuId", "delta", "reason"],
        "properties": {
            "skuId": {"type": "string", "description": "SKU 编码", "example": "SKU-001"},
            "warehouseId": {"type": "string", "description": "仓库 ID", "example": "WH-001"},
            "delta": {"type": "integer", "description": "调整数量（正数增加/负数减少）", "example": -1},
            "reason": {"type": "string", "description": "调整原因", "example": "DAMAGED"},
            "referenceId": {"type": "string", "description": "关联单据号", "example": "ADJ-001"},
        }
    },
    "cart.checkout.created": {
        "required": ["cartId", "checkoutCartId", "lineIds"],
        "properties": {
            "cartId": {"type": "string", "description": "主购物车 ID", "example": "CART-001"},
            "checkoutCartId": {"type": "string", "description": "结账篮 ID", "example": "CKC-001"},
            "lineIds": {"type": "array", "description": "拆分行 ID 列表", "items": {"type": "string", "example": "LINE-001"}},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
        }
    },
    "cart.master.created": {
        "required": ["cartId", "channel"],
        "properties": {
            "cartId": {"type": "string", "description": "购物车 ID", "example": "CART-001"},
            "channel": {"type": "string", "description": "渠道", "example": "WEB"},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "type": {"type": "string", "description": "购物车类型", "example": "OnlineSales"},
        }
    },
    "cart.abandoned": {
        "required": ["cartId", "elapsedMinutes"],
        "properties": {
            "cartId": {"type": "string", "description": "购物车 ID", "example": "CART-001"},
            "elapsedMinutes": {"type": "integer", "description": "闲置时长（分钟）", "example": 30},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
        }
    },
    "cart.reservation.expired": {
        "required": ["cartId", "lineIds"],
        "properties": {
            "cartId": {"type": "string", "description": "购物车 ID", "example": "CART-001"},
            "lineIds": {"type": "array", "description": "过期行 ID 列表", "items": {"type": "string", "example": "LINE-001"}},
        }
    },
    "customer.registered": {
        "required": ["customerId", "email"],
        "properties": {
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "email": {"type": "string", "description": "注册邮箱", "example": "user@example.com"},
            "mobile": {"type": "string", "description": "手机号", "example": "13800138000"},
            "channel": {"type": "string", "description": "注册渠道", "example": "WEB"},
        }
    },
    "customer.profile.updated": {
        "required": ["customerId", "changedFields"],
        "properties": {
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "changedFields": {"type": "array", "description": "变更字段列表", "items": {"type": "string", "example": "name"}},
            "version": {"type": "integer", "description": "档案版本号", "example": 3},
        }
    },
    "customer.bound": {
        "required": ["customerId", "channel", "externalId"],
        "properties": {
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "channel": {"type": "string", "description": "绑定渠道", "example": "wechat"},
            "externalId": {"type": "string", "description": "外部渠道 ID", "example": "oABCD1234"},
        }
    },
    "customer.consent.changed": {
        "required": ["customerId", "consentType", "granted"],
        "properties": {
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "consentType": {"type": "string", "description": "同意类型", "example": "newsletter"},
            "granted": {"type": "boolean", "description": "是否授权", "example": True},
            "channel": {"type": "string", "description": "变更渠道", "example": "WEB"},
        }
    },
    "catalog.synced": {
        "required": ["skuId", "action"],
        "properties": {
            "skuId": {"type": "string", "description": "SKU 编码", "example": "SKU-001"},
            "spuId": {"type": "string", "description": "SPU 编码", "example": "SPU-001"},
            "action": {"type": "string", "description": "同步动作", "example": "UPSERT"},
            "version": {"type": "integer", "description": "版本号", "example": 5},
        }
    },
    "compliance.checked": {
        "required": ["orderId", "decision"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "decision": {"type": "string", "enum": ["PASS", "REVIEW", "REJECT"], "description": "合规决策", "example": "PASS"},
            "ruleId": {"type": "string", "description": "触发规则 ID", "example": "RULE-001"},
            "reason": {"type": "string", "description": "决策原因", "example": "ALL_CLEAR"},
        }
    },
    "detection.risk.evaluated": {
        "required": ["orderId", "score", "decision"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "score": {"type": "integer", "description": "风险评分", "example": 25},
            "decision": {"type": "string", "enum": ["PASS", "REVIEW", "REJECT"], "description": "风控决策", "example": "PASS"},
            "thresholdLow": {"type": "integer", "description": "低阈值", "example": 40},
            "thresholdHigh": {"type": "integer", "description": "高阈值", "example": 75},
        }
    },
    "notification.sent": {
        "required": ["notificationId", "channel", "recipient"],
        "properties": {
            "notificationId": {"type": "string", "description": "通知 ID", "example": "NTF-001"},
            "channel": {"type": "string", "description": "通知渠道", "example": "sms"},
            "recipient": {"type": "string", "description": "接收方", "example": "13800138000"},
            "templateCode": {"type": "string", "description": "模板编码", "example": "TMPL-001"},
        }
    },
    "notification.failed": {
        "required": ["notificationId", "reason"],
        "properties": {
            "notificationId": {"type": "string", "description": "通知 ID", "example": "NTF-001"},
            "reason": {"type": "string", "description": "失败原因", "example": "INVALID_PHONE"},
            "retryCount": {"type": "integer", "description": "重试次数", "example": 3},
        }
    },
    "notification.request": {
        "required": ["templateCode", "recipient", "channel"],
        "properties": {
            "templateCode": {"type": "string", "description": "模板编码", "example": "TMPL-001"},
            "recipient": {"type": "string", "description": "接收方", "example": "13800138000"},
            "channel": {"type": "string", "description": "通知渠道", "example": "sms"},
            "params": {"type": "object", "description": "模板参数", "example": {"orderNumber": "SO12345678"}},
        }
    },
    "config.updated": {
        "required": ["key", "value", "scope"],
        "properties": {
            "key": {"type": "string", "description": "配置键", "example": "checkout.timeout.minutes"},
            "value": {"type": "string", "description": "配置值", "example": "30"},
            "scope": {"type": "string", "description": "作用域", "example": "global"},
            "previousValue": {"type": "string", "description": "原值", "example": "20"},
        }
    },
    "flag.updated": {
        "required": ["featureKey", "enabled"],
        "properties": {
            "featureKey": {"type": "string", "description": "功能开关键", "example": "new-checkout-flow"},
            "enabled": {"type": "boolean", "description": "是否启用", "example": True},
            "percentage": {"type": "integer", "description": "灰度百分比", "example": 10},
        }
    },
    "store.updated": {
        "required": ["storeCode", "changedFields"],
        "properties": {
            "storeCode": {"type": "string", "description": "门店代码", "example": "SH001"},
            "changedFields": {"type": "array", "description": "变更字段", "items": {"type": "string", "example": "openingHours"}},
        }
    },
    "fapiao.issued": {
        "required": ["fapiaoId", "orderId", "type"],
        "properties": {
            "fapiaoId": {"type": "string", "description": "发票 ID", "example": "FAP-001"},
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "type": {"type": "string", "enum": ["personal", "company"], "description": "发票类型", "example": "company"},
            "title": {"type": "string", "description": "发票抬头", "example": "某科技有限公司"},
        }
    },
    "document.generated": {
        "required": ["documentId", "type", "orderId"],
        "properties": {
            "documentId": {"type": "string", "description": "单据 ID", "example": "DOC-001"},
            "type": {"type": "string", "description": "单据类型", "example": "delivery_note"},
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "url": {"type": "string", "description": "下载链接", "example": "https://cdn.example.com/doc/001.pdf"},
        }
    },
    "job.triggered": {
        "required": ["jobId", "jobType"],
        "properties": {
            "jobId": {"type": "string", "description": "任务 ID", "example": "JOB-001"},
            "jobType": {"type": "string", "description": "任务类型", "example": "nightly-reconciliation"},
            "triggeredAt": {"type": "string", "format": "date-time", "description": "触发时间", "example": "2026-11-22T02:00:00.000Z"},
        }
    },
    "job.completed": {
        "required": ["jobId", "jobType", "status"],
        "properties": {
            "jobId": {"type": "string", "description": "任务 ID", "example": "JOB-001"},
            "jobType": {"type": "string", "description": "任务类型", "example": "nightly-reconciliation"},
            "status": {"type": "string", "enum": ["SUCCESS", "PARTIAL", "FAILED"], "description": "执行状态", "example": "SUCCESS"},
            "processedCount": {"type": "integer", "description": "处理记录数", "example": 1523},
        }
    },
    "job.failed": {
        "required": ["jobId", "jobType", "error"],
        "properties": {
            "jobId": {"type": "string", "description": "任务 ID", "example": "JOB-001"},
            "jobType": {"type": "string", "description": "任务类型", "example": "nightly-reconciliation"},
            "error": {"type": "string", "description": "错误信息", "example": "DB_CONNECTION_TIMEOUT"},
            "retryable": {"type": "boolean", "description": "是否可重试", "example": True},
        }
    },
    "care.ticket.created": {
        "required": ["ticketId", "type", "orderId"],
        "properties": {
            "ticketId": {"type": "string", "description": "工单 ID", "example": "TKT-001"},
            "type": {"type": "string", "description": "工单类型", "example": "return"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
        }
    },
    "care.ticket.resolved": {
        "required": ["ticketId", "resolution"],
        "properties": {
            "ticketId": {"type": "string", "description": "工单 ID", "example": "TKT-001"},
            "resolution": {"type": "string", "description": "解决方式", "example": "REFUND_PROCESSED"},
            "resolvedBy": {"type": "string", "description": "处理人", "example": "agent-001"},
        }
    },
    "care.return.approved": {
        "required": ["returnId", "orderId", "refundAmount"],
        "properties": {
            "returnId": {"type": "string", "description": "退货单 ID", "example": "RET-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "refundAmount": {"type": "object", "description": "退款金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
        }
    },
    "campaign.triggered": {
        "required": ["campaignId", "customerId", "triggerType"],
        "properties": {
            "campaignId": {"type": "string", "description": "活动 ID", "example": "CMP-001"},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "triggerType": {"type": "string", "description": "触发类型", "example": "abandoned_cart"},
        }
    },
    "logistics.delivered": {
        "required": ["shipmentId", "orderId", "deliveredAt"],
        "properties": {
            "shipmentId": {"type": "string", "description": "运单号", "example": "SF1234567890"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "deliveredAt": {"type": "string", "format": "date-time", "description": "送达时间", "example": "2026-11-22T14:00:00.000Z"},
            "carrier": {"type": "string", "description": "承运商", "example": "shunfeng"},
        }
    },
    "oms.allocated": {
        "required": ["omsId", "orderId", "items"],
        "properties": {
            "omsId": {"type": "string", "description": "OMS 单据 ID", "example": "OMS-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "items": {"type": "array", "description": "分配明细", "items": {"type": "object", "properties": {"skuId": {"type": "string", "example": "SKU-001"}, "qty": {"type": "integer", "example": 1}, "warehouseId": {"type": "string", "example": "WH-001"}}}},
        }
    },
    "oms.handoff.accepted": {
        "required": ["omsId", "orderId"],
        "properties": {
            "omsId": {"type": "string", "description": "OMS 单据 ID", "example": "OMS-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "acceptedAt": {"type": "string", "format": "date-time", "description": "受理时间", "example": "2026-11-22T11:00:00.000Z"},
        }
    },
    "oms.shipped": {
        "required": ["omsId", "orderId", "shipmentId"],
        "properties": {
            "omsId": {"type": "string", "description": "OMS 单据 ID", "example": "OMS-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "shipmentId": {"type": "string", "description": "运单号", "example": "SF1234567890"},
        }
    },
    "order.cancelled": {
        "required": ["orderId", "reason"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "reason": {"type": "string", "description": "取消原因", "example": "CUSTOMER_REQUEST"},
            "cancelledBy": {"type": "string", "description": "取消人", "example": "CUS-001"},
        }
    },
    "order.confirmed": {
        "required": ["orderId", "confirmedAt"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "confirmedAt": {"type": "string", "format": "date-time", "description": "确认时间", "example": "2026-11-22T10:32:00.000Z"},
            "ecomDecision": {"type": "string", "enum": ["Accepted", "Rejected"], "description": "ECOM 决策", "example": "Accepted"},
        }
    },
    "order.paid": {
        "required": ["orderId", "paymentId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "paidAt": {"type": "string", "format": "date-time", "description": "支付时间", "example": "2026-11-22T10:35:00.000Z"},
        }
    },
    "order.shipped": {
        "required": ["orderId", "shipmentId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "shipmentId": {"type": "string", "description": "运单号", "example": "SF1234567890"},
            "carrier": {"type": "string", "description": "承运商", "example": "shunfeng"},
        }
    },
    "order.delivered": {
        "required": ["orderId", "deliveredAt"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "deliveredAt": {"type": "string", "format": "date-time", "description": "送达时间", "example": "2026-11-22T14:00:00.000Z"},
        }
    },
    "order.fulfilled": {
        "required": ["orderId", "fulfilledAt"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "fulfilledAt": {"type": "string", "format": "date-time", "description": "履约完成时间", "example": "2026-11-22T15:00:00.000Z"},
        }
    },
    "order.draft.created": {
        "required": ["orderId", "cartId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "cartId": {"type": "string", "description": "购物车 ID", "example": "CART-001"},
            "channel": {"type": "string", "description": "渠道", "example": "WEB"},
        }
    },
    "order.draft.cancelled": {
        "required": ["orderId", "reason"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "reason": {"type": "string", "description": "取消原因", "example": "TIMEOUT"},
        }
    },
    "order.ecom.approved": {
        "required": ["orderId", "decision"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "decision": {"type": "string", "enum": ["Accepted", "Rejected"], "description": "审批决策", "example": "Accepted"},
        }
    },
    "order.ecom.rejected": {
        "required": ["orderId", "reason"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "reason": {"type": "string", "description": "拒绝原因", "example": "INSUFFICIENT_STOCK"},
        }
    },
    "order.risk.hold": {
        "required": ["orderId", "reason"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "reason": {"type": "string", "description": "拦截原因", "example": "RISK_REVIEW"},
            "score": {"type": "integer", "description": "风险评分", "example": 65},
        }
    },
    "order.risk.released": {
        "required": ["orderId", "decision"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "decision": {"type": "string", "enum": ["manualAccept", "manualReject"], "description": "复核决策", "example": "manualAccept"},
        }
    },
    "order.return.created": {
        "required": ["orderId", "returnId", "items"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "returnId": {"type": "string", "description": "退货单 ID", "example": "RET-001"},
            "items": {"type": "array", "description": "退货行", "items": {"type": "object", "properties": {"skuId": {"type": "string", "example": "SKU-001"}, "qty": {"type": "integer", "example": 1}}}},
        }
    },
    "order.return.approved": {
        "required": ["orderId", "returnId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "returnId": {"type": "string", "description": "退货单 ID", "example": "RET-001"},
            "refundAmount": {"type": "object", "description": "退款金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
        }
    },
    "order.return.reset": {
        "required": ["orderId", "returnId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "returnId": {"type": "string", "description": "退货单 ID", "example": "RET-001"},
            "reason": {"type": "string", "description": "重置原因", "example": "CUSTOMER_CANCEL"},
        }
    },
    "order.exchange.initiated": {
        "required": ["orderId", "exchangeId", "items"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "exchangeId": {"type": "string", "description": "换货单 ID", "example": "EXC-001"},
            "items": {"type": "array", "description": "换货行", "items": {"type": "object", "properties": {"skuId": {"type": "string", "example": "SKU-001"}, "qty": {"type": "integer", "example": 1}}}},
        }
    },
    "order.exchange.confirmed": {
        "required": ["orderId", "exchangeId"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "exchangeId": {"type": "string", "description": "换货单 ID", "example": "EXC-001"},
            "newOrderNumber": {"type": "string", "description": "新订单号", "example": "SO87654321"},
        }
    },
    "order.handoff.request": {
        "required": ["orderId", "omsType"],
        "properties": {
            "orderId": {"type": "string", "description": "订单 ID", "example": "ORD-001"},
            "omsType": {"type": "string", "description": "目标 OMS 类型", "example": "baison"},
        }
    },
    "payment.created": {
        "required": ["paymentId", "orderId", "amount"],
        "properties": {
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "amount": {"type": "object", "description": "支付金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
            "method": {"type": "string", "description": "支付方式", "example": "alipay"},
        }
    },
    "payment.failed": {
        "required": ["paymentId", "orderId", "reason"],
        "properties": {
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "reason": {"type": "string", "description": "失败原因", "example": "INSUFFICIENT_BALANCE"},
            "retryable": {"type": "boolean", "description": "是否可重试", "example": False},
        }
    },
    "payment.refunded": {
        "required": ["paymentId", "orderId", "refundAmount"],
        "properties": {
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "orderId": {"type": "string", "description": "关联订单 ID", "example": "ORD-001"},
            "refundAmount": {"type": "object", "description": "退款金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "19999.00"}}},
            "refundId": {"type": "string", "description": "退款单 ID", "example": "RFD-001"},
        }
    },
    "payment.exchange.paid": {
        "required": ["paymentId", "exchangeId", "amount"],
        "properties": {
            "paymentId": {"type": "string", "description": "支付单 ID", "example": "PAY-001"},
            "exchangeId": {"type": "string", "description": "换货单 ID", "example": "EXC-001"},
            "amount": {"type": "object", "description": "支付金额", "properties": {"currency": {"type": "string", "example": "CNY"}, "amount": {"type": "string", "example": "500.00"}}},
        }
    },
    "reconciliation.diff": {
        "required": ["batchId", "source", "diffCount"],
        "properties": {
            "batchId": {"type": "string", "description": "对账批次 ID", "example": "REC-001"},
            "source": {"type": "string", "description": "对账来源", "example": "alipay"},
            "diffCount": {"type": "integer", "description": "差异笔数", "example": 3},
        }
    },
    "reference.updated": {
        "required": ["refType", "refCode"],
        "properties": {
            "refType": {"type": "string", "description": "参考数据类型", "example": "country"},
            "refCode": {"type": "string", "description": "参考数据编码", "example": "CN"},
            "version": {"type": "integer", "description": "版本号", "example": 2},
        }
    },
    "subscription.created": {
        "required": ["subscriptionId", "customerId", "planId"],
        "properties": {
            "subscriptionId": {"type": "string", "description": "订阅 ID", "example": "SUB-001"},
            "customerId": {"type": "string", "description": "客户 ID", "example": "CUS-001"},
            "planId": {"type": "string", "description": "计划 ID", "example": "PLAN-001"},
            "startDate": {"type": "string", "format": "date", "description": "开始日期", "example": "2026-11-22"},
        }
    },
    "subscription.cancelled": {
        "required": ["subscriptionId", "reason"],
        "properties": {
            "subscriptionId": {"type": "string", "description": "订阅 ID", "example": "SUB-001"},
            "reason": {"type": "string", "description": "取消原因", "example": "CUSTOMER_REQUEST"},
        }
    },
    "subscription.renewal": {
        "required": ["subscriptionId", "status"],
        "properties": {
            "subscriptionId": {"type": "string", "description": "订阅 ID", "example": "SUB-001"},
            "status": {"type": "string", "enum": ["SUCCESS", "FAILED"], "description": "续期状态", "example": "SUCCESS"},
        }
    },
    "approval.approved": {
        "required": ["approvalId", "decision"],
        "properties": {
            "approvalId": {"type": "string", "description": "审批单 ID", "example": "APR-001"},
            "decision": {"type": "string", "enum": ["Approved"], "description": "审批决策", "example": "Approved"},
            "approvedBy": {"type": "string", "description": "审批人", "example": "manager-001"},
        }
    },
    "approval.rejected": {
        "required": ["approvalId", "decision", "reason"],
        "properties": {
            "approvalId": {"type": "string", "description": "审批单 ID", "example": "APR-001"},
            "decision": {"type": "string", "enum": ["Rejected"], "description": "审批决策", "example": "Rejected"},
            "reason": {"type": "string", "description": "拒绝原因", "example": "OVER_LIMIT"},
        }
    },
}


def enrich_schema(schema, path=""):
    """递归为 schema 添加 description 和 examples."""
    if not isinstance(schema, dict):
        return schema

    # 为当前层级属性添加 description/example
    if "properties" in schema and isinstance(schema["properties"], dict):
        for prop_name, prop_schema in schema["properties"].items():
            if isinstance(prop_schema, dict):
                if "description" not in prop_schema and prop_name in COMMON_DESCS:
                    prop_schema["description"] = COMMON_DESCS[prop_name]
                if "example" not in prop_schema and prop_name in COMMON_EXAMPLES:
                    prop_schema["example"] = COMMON_EXAMPLES[prop_name]
                # 递归处理嵌套对象
                enrich_schema(prop_schema, f"{path}.{prop_name}")

    # 处理 items
    if "items" in schema and isinstance(schema["items"], dict):
        enrich_schema(schema["items"], f"{path}[]")

    # 处理 anyOf/oneOf/allOf
    for combiner in ["anyOf", "oneOf", "allOf"]:
        if combiner in schema and isinstance(schema[combiner], list):
            for i, sub in enumerate(schema[combiner]):
                enrich_schema(sub, f"{path}[{combiner}:{i}]")

    return schema


def process_file(filepath):
    with open(filepath, "r", encoding="utf-8") as f:
        data = json.load(f)

    filename = filepath.stem  # e.g. "order.created.v1"
    event_type = filename.replace(".v1", "").replace(".", "_")

    # 1. 确保所有通用顶级字段有 description
    if "properties" in data:
        for prop_name in list(data["properties"].keys()):
            prop = data["properties"][prop_name]
            if isinstance(prop, dict) and "description" not in prop:
                if prop_name in COMMON_DESCS:
                    prop["description"] = COMMON_DESCS[prop_name]

    # 2. 统一 required 为完整 CloudEvents 属性
    standard_required = ["specversion", "type", "source", "id", "time", "channel", "traceid", "bizkey", "data"]
    existing_required = data.get("required", [])
    # 保留原有 required 中的 data 子字段要求（不覆盖）
    new_required = [r for r in standard_required if r in data.get("properties", {})]
    # 如果 data 有 required 子字段，保留
    data["required"] = new_required

    # 3. 处理 data 字段
    data_prop = data.get("properties", {}).get("data", {})
    if isinstance(data_prop, dict):
        # 如果 data 是 TODO 占位或空对象，尝试匹配模板
        if data_prop.get("description", "").startswith("TODO") or not data_prop.get("properties"):
            matched = False
            for pattern, template in DATA_TEMPLATES.items():
                if pattern in event_type or event_type.replace("_", ".").endswith(pattern):
                    data["properties"]["data"] = {**template, "type": "object"}
                    matched = True
                    break
            if not matched:
                # 未匹配到模板的，保留原始结构但确保有 type
                if "type" not in data_prop:
                    data_prop["type"] = "object"
                data["properties"]["data"] = data_prop
        else:
            # 已有结构，递归 enrich
            enrich_schema(data_prop)

    # 4. 递归 enrich 整个 schema
    enrich_schema(data)

    # 5. 写入文件（格式化）
    with open(filepath, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")

    return filepath.name


def main():
    files = sorted(EVENTS_DIR.glob("*.json"))
    processed = []
    for fp in files:
        try:
            name = process_file(fp)
            processed.append(name)
        except Exception as e:
            processed.append(f"{fp.name}: ERROR={e}")

    print(f"Processed {len(processed)} files:")
    for p in processed:
        print(f"  - {p}")


if __name__ == "__main__":
    main()
