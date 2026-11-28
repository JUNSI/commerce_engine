package com.deepcommerce.adapterframework.spi;

import java.util.List;
import java.util.Map;

/**
 * CRM Adapter SPI — 统一对接主流 CRM（Salesforce, HubSpot, Zoho, WebPower, 有赞等）。
 *
 * <p>核心能力：
 * <ul>
 *   <li>联系人/客户 同步（双向）</li>
 *   <li>标签/分群 管理</li>
 *   <li>营销事件/活动 触发</li>
 *   <li>行为事件 追踪</li>
 *   <li>Webhook 事件 接收</li>
 * </ul>
 */
public interface CrmAdapter {

    String vendor();

    /* ========== Contact / Customer ========== */

    /** 创建或更新联系人（Upsert）。profile 为 CE 标准字段映射后的数据。 */
    String syncContact(String customerId, Map<String, Object> profile);

    /** 按 customerId 查询 CRM 侧联系人。 */
    String queryContact(String customerId);

    /** 删除联系人。 */
    String deleteContact(String customerId);

    /* ========== Tag / Segment ========== */

    /** 为联系人添加标签。 */
    String addTags(String customerId, List<String> tags);

    /** 为联系人移除标签。 */
    String removeTags(String customerId, List<String> tags);

    /** 查询联系人所属标签。 */
    String queryTags(String customerId);

    /* ========== Campaign / Marketing ========== */

    /** 触发营销活动（如邮件、短信）。 */
    String sendCampaign(String campaignId, List<String> customerIds, Map<String, Object> content);

    /* ========== Event Tracking ========== */

    /** 上报行为事件（订单、浏览、点击等）。 */
    String trackEvent(String customerId, String eventType, Map<String, Object> properties);

    /* ========== Health ========== */

    String health();
}
