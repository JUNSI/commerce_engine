package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.AdapterMetric;
import com.deepcommerce.adminbff.domain.adapter.AdapterMetricRepository;
import com.deepcommerce.adminbff.domain.adapter.CallLog;
import com.deepcommerce.adminbff.domain.adapter.CallLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Hourly aggregator that computes adapter metrics from call_logs.
 * Produces real, up-to-date metric windows for the IC sync monitor charts.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdapterMetricAggregator {

    private final CallLogRepository callLogRepository;
    private final AdapterMetricRepository adapterMetricRepository;

    @SchedulerLock(name = "adminBffAdapterMetricAggregate", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelay = 3_600_000) // every hour
    @Transactional
    public void aggregate() {
        LocalDateTime windowEnd = LocalDateTime.now();
        LocalDateTime windowStart = windowEnd.minusHours(1).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime windowEndAligned = windowStart.plusHours(1);

        List<CallLog> logs = callLogRepository.findTop50ByOrderByCreatedAtDesc();
        // Filter to the last hour
        List<CallLog> hourLogs = logs.stream()
                .filter(cl -> cl.getCreatedAt() != null
                        && !cl.getCreatedAt().isBefore(windowStart)
                        && cl.getCreatedAt().isBefore(windowEndAligned))
                .toList();

        if (hourLogs.isEmpty()) {
            log.debug("No call logs in window {} ~ {}, skipping metric aggregation", windowStart, windowEndAligned);
            return;
        }

        Map<String, List<CallLog>> byVendor = hourLogs.stream()
                .collect(Collectors.groupingBy(cl -> cl.getAdapterVendor() != null ? cl.getAdapterVendor() : "unknown"));

        for (Map.Entry<String, List<CallLog>> entry : byVendor.entrySet()) {
            String vendor = entry.getKey();
            List<CallLog> vendorLogs = entry.getValue();

            int total = vendorLogs.size();
            long successCount = vendorLogs.stream().filter(cl -> "SUCCESS".equals(cl.getStatus())).count();
            long failCount = total - successCount;

            List<Integer> latencies = vendorLogs.stream()
                    .map(CallLog::getDurationMs)
                    .filter(d -> d != null)
                    .sorted()
                    .toList();

            int avgLat = latencies.isEmpty() ? 0 : latencies.stream().mapToInt(Integer::intValue).sum() / latencies.size();
            int p99 = latencies.isEmpty() ? 0 : latencies.get((int) (latencies.size() * 0.99));

            BigDecimal rate = total == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(successCount * 100.0 / total).setScale(2, RoundingMode.HALF_UP);

            // Approximate QPS: total calls divided by 3600 seconds
            int qps = total / 3600;
            if (qps == 0 && total > 0) qps = 1;

            AdapterMetric metric = new AdapterMetric();
            metric.setAdapterVendor(vendor);
            metric.setWindowStart(windowStart);
            metric.setWindowEnd(windowEndAligned);
            metric.setTotalCalls(total);
            metric.setSuccessCalls((int) successCount);
            metric.setFailureCalls((int) failCount);
            metric.setSuccessRate(rate);
            metric.setAvgLatencyMs(avgLat);
            metric.setP99LatencyMs(p99);
            metric.setQps(qps);

            adapterMetricRepository.save(metric);
            log.info("Aggregated metrics for {} in window {} ~ {}: total={}, successRate={}%",
                    vendor, windowStart, windowEndAligned, total, rate);
        }
    }
}
