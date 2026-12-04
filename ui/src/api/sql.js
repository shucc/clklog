import request from "@/utils/request";

// 执行只读 SQL 查询
export function executeSql(data) {
  return request({
    url: "/sql/query",
    method: "post",
    data
  });
}
