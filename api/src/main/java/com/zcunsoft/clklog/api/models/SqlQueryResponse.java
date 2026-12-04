package com.zcunsoft.clklog.api.models;

import java.util.List;
import java.util.Map;

/**
 * 自定义 SQL 查询结果.
 */
public class SqlQueryResponse {

    /** 结果列名. */
    private List<String> columns;

    /** 结果数据，每行是一个「列名 -> 值」的映射. */
    private List<Map<String, Object>> rows;

    /** 实际返回行数. */
    private int rowCount;

    /** 执行耗时（毫秒）. */
    private long elapsedMs;

    /** 是否触发了行数上限. */
    private boolean truncated;

    public List<String> getColumns() {
        return columns;
    }

    public void setColumns(List<String> columns) {
        this.columns = columns;
    }

    public List<Map<String, Object>> getRows() {
        return rows;
    }

    public void setRows(List<Map<String, Object>> rows) {
        this.rows = rows;
    }

    public int getRowCount() {
        return rowCount;
    }

    public void setRowCount(int rowCount) {
        this.rowCount = rowCount;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public void setTruncated(boolean truncated) {
        this.truncated = truncated;
    }
}
