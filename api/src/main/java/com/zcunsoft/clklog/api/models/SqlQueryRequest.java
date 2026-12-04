package com.zcunsoft.clklog.api.models;

/**
 * 自定义 SQL 查询请求.
 */
public class SqlQueryRequest {

    /** SQL 语句，只允许只读查询. */
    private String sql;

    /** 最大返回行数，为空时使用服务端默认值. */
    private Integer maxRows;

    public String getSql() {
        return sql;
    }

    public void setSql(String sql) {
        this.sql = sql;
    }

    public Integer getMaxRows() {
        return maxRows;
    }

    public void setMaxRows(Integer maxRows) {
        this.maxRows = maxRows;
    }
}
