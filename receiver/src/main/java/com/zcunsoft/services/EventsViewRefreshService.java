package com.zcunsoft.services;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 自动刷新 events 视图，把所有自定义 properties 字段展开成普通列.
 */
@Component
public class EventsViewRefreshService {

    private static final Logger logger = LogManager.getLogger(EventsViewRefreshService.class);

    @Resource(name = "clickHouseJdbcTemplate")
    private JdbcTemplate clickHouseJdbcTemplate;

    @Value("${clklog-receiver.events-view-db:clklog}")
    private String logDb;

    private volatile Set<String> lastKeys = Collections.emptySet();

    @Scheduled(initialDelayString = "${receiver.events-view-initial-delay-ms:10000}",
            fixedDelayString = "${receiver.events-view-refresh-ms:60000}")
    public void refresh() {
        try {
            Set<String> keys = loadCustomKeys();
            if (keys.equals(lastKeys)) {
                return;
            }
            String sql = buildViewSql(keys);
            clickHouseJdbcTemplate.execute(sql);
            clickHouseJdbcTemplate.execute(sql.replace("CREATE OR REPLACE VIEW clklog.events",
                    "CREATE OR REPLACE VIEW default.events"));
            lastKeys = keys;
            logger.info("events 视图已自动刷新，自定义字段数：{}", keys.size());
        } catch (Exception e) {
            logger.error("自动刷新 events 视图失败", e);
        }
    }

    private Set<String> loadCustomKeys() {
        Set<String> reserved = new HashSet<String>();
        List<String> baseColumns = clickHouseJdbcTemplate.queryForList(
                "SELECT name FROM system.columns WHERE database=? AND table='log_analysis'",
                String.class, logDb);
        reserved.addAll(baseColumns);
        reserved.add("date");
        reserved.add("time");
        reserved.add("properties");

        List<String> rows = clickHouseJdbcTemplate.queryForList(
                "SELECT DISTINCT arrayJoin(JSONExtractKeys(properties)) AS k FROM " + logDb
                        + ".log_analysis WHERE properties != '' ORDER BY k",
                String.class);

        Set<String> keys = new HashSet<String>();
        for (String row : rows) {
            if (row != null && !reserved.contains(row)) {
                keys.add(row);
            }
        }
        return keys;
    }

    private String buildViewSql(Set<String> keys) {
        StringBuilder sb = new StringBuilder();
        sb.append("CREATE OR REPLACE VIEW clklog.events AS\n");
        sb.append("SELECT\n");
        sb.append("    * REPLACE (fromUnixTimestamp64Milli(toInt64(time)) AS time),\n");
        sb.append("    stat_date AS date");
        List<String> sorted = new java.util.ArrayList<String>(keys);
        Collections.sort(sorted);
        for (String key : sorted) {
            sb.append(",\n    JSONExtractString(properties, '")
                    .append(key.replace("'", "''"))
                    .append("') AS `")
                    .append(key.replace("`", "``"))
                    .append("`");
        }
        sb.append("\nFROM ").append(logDb).append(".log_analysis");
        return sb.toString();
    }
}
