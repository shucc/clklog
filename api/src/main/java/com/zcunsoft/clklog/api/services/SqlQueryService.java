package com.zcunsoft.clklog.api.services;

import com.zcunsoft.clklog.api.models.SqlQueryResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义 SQL 查询服务：只执行只读语句，并强制限制返回行数与执行时间.
 */
@Service
public class SqlQueryService {

    /** 允许的首关键字，均为只读语句. */
    private static final List<String> ALLOWED_FIRST_KEYWORDS = Arrays.asList(
            "SELECT", "WITH", "SHOW", "DESCRIBE", "DESC", "EXPLAIN");

    /** 明确的写操作或危险关键字，一律拒绝. */
    private static final Pattern DANGEROUS_PATTERN = Pattern.compile(
            "(?i)\\b(insert|update|delete|drop|alter|create|truncate|rename|attach|detach|optimize|system|kill|grant|revoke|set|merge|replace|format|into|outfile)\\b");

    private static final Pattern FIRST_KEYWORD_PATTERN = Pattern.compile("^([a-zA-Z]+)");

    @Resource
    private NamedParameterJdbcTemplate clickHouseJdbcTemplate;

    @Value("${clklog-api.sql-query.max-rows:1000}")
    private int defaultMaxRows;

    @Value("${clklog-api.sql-query.timeout-seconds:30}")
    private int timeoutSeconds;

    /**
     * 执行只读 SQL 查询.
     *
     * @param rawSql  用户输入的 SQL
     * @param reqMaxRows 用户期望的最大行数，可为空
     * @return 查询结果
     */
    public SqlQueryResponse query(String rawSql, Integer reqMaxRows) {
        int maxRows = resolveMaxRows(reqMaxRows);
        String sql = normalizeAndValidate(rawSql, maxRows);

        JdbcTemplate jdbcTemplate = clickHouseJdbcTemplate.getJdbcTemplate();
        jdbcTemplate.setQueryTimeout(timeoutSeconds);

        long start = System.currentTimeMillis();
        SqlQueryResponse response = jdbcTemplate.query(sql, new ResultSetExtractor<SqlQueryResponse>() {
            @Override
            public SqlQueryResponse extractData(ResultSet rs) throws SQLException {
                SqlQueryResponse result = new SqlQueryResponse();
                ResultSetMetaData meta = rs.getMetaData();
                int columnCount = meta.getColumnCount();

                List<String> columns = new ArrayList<String>(columnCount);
                for (int i = 1; i <= columnCount; i++) {
                    columns.add(meta.getColumnLabel(i));
                }
                result.setColumns(columns);

                List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<String, Object>(columnCount);
                    for (int i = 1; i <= columnCount; i++) {
                        Object value = rs.getObject(i);
                        if (value != null && !(value instanceof String)
                                && !(value instanceof Number) && !(value instanceof Boolean)) {
                            value = String.valueOf(value);
                        }
                        row.put(columns.get(i - 1), value);
                    }
                    rows.add(row);
                }
                result.setRows(rows);
                result.setRowCount(rows.size());
                result.setTruncated(rows.size() >= maxRows);
                return result;
            }
        });
        response.setElapsedMs(System.currentTimeMillis() - start);
        return response;
    }

    /**
     * 计算本次实际允许的最大行数.
     */
    private int resolveMaxRows(Integer reqMaxRows) {
        int configured = defaultMaxRows > 0 ? defaultMaxRows : 1000;
        if (reqMaxRows == null || reqMaxRows <= 0) {
            return configured;
        }
        return Math.min(reqMaxRows, configured);
    }

    /**
     * 校验并规范化 SQL，只允许单条只读语句，并强制加上 LIMIT.
     */
    private String normalizeAndValidate(String rawSql, int maxRows) {
        if (rawSql == null || rawSql.trim().isEmpty()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }

        String sql = rawSql.trim();
        while (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).trim();
        }
        if (sql.isEmpty()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }
        if (sql.contains(";")) {
            throw new IllegalArgumentException("不允许一次执行多条 SQL");
        }

        Matcher firstMatcher = FIRST_KEYWORD_PATTERN.matcher(sql);
        if (!firstMatcher.find()) {
            throw new IllegalArgumentException("无法识别 SQL 语句类型");
        }
        String firstKeyword = firstMatcher.group(1).toUpperCase();
        if (!ALLOWED_FIRST_KEYWORDS.contains(firstKeyword)) {
            throw new IllegalArgumentException("只允许 SELECT / WITH / SHOW / DESCRIBE / EXPLAIN 等只读语句");
        }
        if (DANGEROUS_PATTERN.matcher(sql).find()) {
            throw new IllegalArgumentException("SQL 中包含禁止使用的关键字");
        }

        if ("SELECT".equals(firstKeyword) || "WITH".equals(firstKeyword)) {
            sql = "SELECT * FROM (" + sql + ") AS clklog_sql_query LIMIT " + maxRows;
        }
        return sql;
    }
}
