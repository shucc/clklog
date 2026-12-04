#!/usr/bin/env python3
"""根据 clklog.log_analysis.properties 中已出现的字段，重建 default.events 视图。

用法（在装了 ClickHouse 的机器上）：
  CK_USER_NAME=default CK_USER_PWD=xxx python3 generate_events_view.py

可选环境变量：
  CK_HOST=127.0.0.1  CK_PORT=8123  CK_LOG_DB=clklog  VIEW_NAME=default.events
"""

import os
import sys
import urllib.parse
import urllib.request


def query(sql):
    host = os.environ.get("CK_HOST", "127.0.0.1")
    port = os.environ.get("CK_PORT", "8123")
    user = os.environ.get("CK_USER_NAME", "default")
    password = os.environ.get("CK_USER_PWD", "")
    params = urllib.parse.urlencode({"user": user, "password": password})
    url = "http://{}:{}/?{}".format(host, port, params)
    req = urllib.request.Request(url, data=sql.encode("utf-8"), method="POST")
    with urllib.request.urlopen(req, timeout=60) as resp:
        return resp.read().decode("utf-8").strip()


def parse_tab_separated(text):
    rows = []
    for line in text.splitlines():
        line = line.strip()
        if line:
            rows.append(line.split("\t"))
    return rows


def main():
    db = os.environ.get("CK_LOG_DB", "clklog")
    view = os.environ.get("VIEW_NAME", "default.events")

    base_cols = [r[0] for r in parse_tab_separated(query(
        "SELECT name FROM system.columns WHERE database='{}' AND table='log_analysis'".format(db)
    ))]

    key_rows = parse_tab_separated(query(
        "SELECT DISTINCT arrayJoin(JSONExtractKeys(properties)) AS k "
        "FROM {}.log_analysis WHERE properties != '' ORDER BY k".format(db)
    ))
    custom_keys = [r[0] for r in key_rows]

    reserved = set(base_cols) | {"date", "time", "properties"}
    custom_keys = [k for k in custom_keys if k not in reserved]

    lines = [
        "CREATE OR REPLACE VIEW {} AS".format(view),
        "SELECT",
        "    * REPLACE (fromUnixTimestamp64Milli(toInt64(time)) AS time),",
        "    stat_date AS date,",
    ]
    for idx, key in enumerate(custom_keys):
        escaped_key = key.replace("'", "''")
        alias = key.replace("`", "``")
        comma = "," if idx < len(custom_keys) - 1 else ""
        lines.append("    JSONExtractString(properties, '{}') AS `{}`{}".format(escaped_key, alias, comma))
    lines.append("FROM {}.log_analysis".format(db))

    sql = "\n".join(lines)
    print(sql, file=sys.stderr)
    query(sql)
    print("视图 {} 已重建，自定义字段数：{}".format(view, len(custom_keys)), file=sys.stderr)


if __name__ == "__main__":
    main()
