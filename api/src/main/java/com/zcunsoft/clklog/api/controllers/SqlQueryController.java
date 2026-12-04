package com.zcunsoft.clklog.api.controllers;

import com.zcunsoft.clklog.api.models.ResponseBase;
import com.zcunsoft.clklog.api.models.SqlQueryRequest;
import com.zcunsoft.clklog.api.models.SqlQueryResponse;
import com.zcunsoft.clklog.api.services.SqlQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/**
 * 自定义 SQL 查询接口.
 */
@RestController
@RequestMapping(path = "sql")
@Tag(name = "自定义SQL查询", description = "只读查询 ClickHouse 数据")
public class SqlQueryController {

    private static final Logger logger = LoggerFactory.getLogger(SqlQueryController.class);

    @Resource
    private SqlQueryService sqlQueryService;

    @Operation(summary = "执行只读 SQL 查询")
    @RequestMapping(path = "/query", method = RequestMethod.POST)
    public ResponseBase<SqlQueryResponse> query(@RequestBody SqlQueryRequest request) {
        try {
            return ResponseBase.ok(sqlQueryService.query(request.getSql(), request.getMaxRows()));
        } catch (IllegalArgumentException e) {
            return ResponseBase.fail(e.getMessage());
        } catch (Exception e) {
            logger.error("自定义 SQL 查询失败", e);
            String message = e.getMessage();
            return ResponseBase.fail("查询失败：" + (message == null ? e.getClass().getSimpleName() : message));
        }
    }
}
