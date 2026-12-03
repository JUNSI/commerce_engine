package com.deepcommerce.apps.management.reporting;

import java.util.regex.Pattern;

final class OrderExportTaskReference {
    static final String PATH = "order-csv-{jobNumber:[0-9a-f]{32}}";
    private static final Pattern JOB_NUMBER = Pattern.compile("[0-9a-f]{32}");

    private OrderExportTaskReference() {}

    static String of(String jobNumber) {
        if (jobNumber == null || !JOB_NUMBER.matcher(jobNumber).matches()) {
            throw ManagementOrderExportAccess.unavailable();
        }
        return "order-csv-" + jobNumber;
    }
}
