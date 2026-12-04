<template>
  <div class="public-block">
    <div class="Overview public-hoverItem" style="padding: 25px">
      <div class="public-firstHead">自定义SQL查询</div>

      <el-alert
        class="sql-tip"
        title="只读查询：仅允许 SELECT / WITH / SHOW / DESCRIBE / EXPLAIN，禁止写操作；结果最多返回设定行数，超时 30 秒。自定义字段可直接用 events 视图查询。"
        type="info"
        :closable="false"
        show-icon
      />

      <div class="sql-toolbar">
        <el-select v-model="maxRows" size="small" style="width: 140px" placeholder="最大行数">
          <el-option :value="100" label="100 行" />
          <el-option :value="500" label="500 行" />
          <el-option :value="1000" label="1000 行" />
          <el-option :value="5000" label="5000 行（受服务端限制）" />
        </el-select>
        <el-button size="small" type="primary" icon="el-icon-caret-right" :loading="loading" @click="run">
          执行查询
        </el-button>
        <el-button size="small" icon="el-icon-delete" @click="clear">清空</el-button>
        <div class="sql-shortcuts">
          <el-button size="mini" type="text" @click="loadRecent">最近事件</el-button>
          <el-button size="mini" type="text" @click="saveCurrent">保存当前SQL</el-button>
          <el-button size="mini" type="text" @click="openHistory">历史查询</el-button>
          <el-button size="mini" type="text" @click="openSaved">保存的查询</el-button>
        </div>
      </div>

      <div class="sql-input-wrap">
        <el-input
          ref="sqlInput"
          v-model="sql"
          type="textarea"
          :rows="8"
          size="small"
          placeholder="请输入 SELECT 语句，输入字段名或 SQL 关键字会自动提示，例如：SELECT * FROM events ORDER BY time DESC LIMIT 100"
          spellcheck="false"
          @input="handleSqlInput"
          @keydown.native="handleSqlKeydown"
          @click.native="handleSqlClick"
        />
        <div v-if="suggestions.length > 0" class="sql-suggestions">
          <div
            v-for="(item, index) in suggestions"
            :key="item"
            :class="['sql-suggestion', { active: index === activeSuggestionIndex }]"
            @mousedown.prevent="applySuggestion(item)"
          >
            {{ item }}
          </div>
        </div>
      </div>

      <el-alert v-if="error" class="sql-error" :title="error" type="error" :closable="false" show-icon />

      <div v-if="hasResult" class="sql-result">
        <div class="sql-summary">
          共 {{ rowCount }} 行 · 耗时 {{ elapsedMs }} ms
          <span v-if="truncated" class="sql-truncated">（结果可能超过上限，已被截断）</span>
        </div>
        <el-table
          :data="rows"
          border
          v-loading="loading"
          max-height="520"
          :header-cell-style="headerCellStyle"
          :cell-style="{ textAlign: 'left' }"
          empty-text="查询成功，但没有返回数据"
          class="public-radius"
        >
          <el-table-column type="index" label="序号" width="80" align="center" />
          <el-table-column
            v-for="col in columns"
            :key="col"
            :prop="col"
            :label="col"
            min-width="160"
            show-overflow-tooltip
          />
        </el-table>
      </div>
    </div>

    <el-dialog title="历史查询（最多100条）" :visible.sync="historyVisible" width="700px">
      <div v-if="historyList.length === 0" class="query-empty">暂无历史查询</div>
      <div v-for="item in historyList" :key="item.id" class="query-item" @click="applyQuery(item)">
        <div class="query-time">{{ formatTime(item.time) }}</div>
        <pre class="query-sql">{{ item.sql }}</pre>
      </div>
      <div slot="footer" class="query-footer">
        <el-button size="mini" type="danger" @click="clearStore('history')">清空历史</el-button>
        <el-button size="mini" @click="historyVisible = false">关闭</el-button>
      </div>
    </el-dialog>

    <el-dialog title="保存的查询（最多100条）" :visible.sync="savedVisible" width="700px">
      <div v-if="savedList.length === 0" class="query-empty">暂无保存的查询，点击“保存当前SQL”添加</div>
      <div v-for="item in savedList" :key="item.id" class="query-item" @click="applyQuery(item)">
        <div class="query-time">{{ formatTime(item.time) }}</div>
        <pre class="query-sql">{{ item.sql }}</pre>
      </div>
      <div slot="footer" class="query-footer">
        <el-button size="mini" type="danger" @click="clearStore('saved')">清空保存</el-button>
        <el-button size="mini" @click="savedVisible = false">关闭</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
import { executeSql } from "@/api/sql";

const HISTORY_KEY = "clklog_sql_history";
const SAVED_KEY = "clklog_sql_saved";
const MAX_STORE = 100;
const RECENT_SQL = "SELECT * FROM events ORDER BY time DESC LIMIT 100";

const SQL_KEYWORDS = [
  "SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "NULL", "IS", "IN", "LIKE", "BETWEEN",
  "AS", "ORDER BY", "GROUP BY", "HAVING", "LIMIT", "OFFSET", "ASC", "DESC", "DISTINCT",
  "JOIN", "LEFT JOIN", "RIGHT JOIN", "INNER JOIN", "ON", "UNION ALL", "CASE", "WHEN",
  "THEN", "ELSE", "END", "WITH", "events", "clklog.log_analysis"
];

const SQL_FUNCTIONS = [
  "count()", "sum()", "avg()", "min()", "max()", "now()", "today()", "toDateTime()",
  "toInt64()", "JSONExtractString()"
];

export default {
  name: "SqlQueryIndex",
  data() {
    return {
      sql: "",
      maxRows: 1000,
      columns: [],
      rows: [],
      rowCount: 0,
      elapsedMs: 0,
      truncated: false,
      loading: false,
      error: "",
      hasResult: false,
      fieldNames: [],
      suggestions: [],
      activeSuggestionIndex: 0,
      historyVisible: false,
      savedVisible: false,
      historyList: [],
      savedList: []
    };
  },
  computed: {
    candidates() {
      const set = new Set();
      SQL_KEYWORDS.forEach((item) => set.add(item));
      SQL_FUNCTIONS.forEach((item) => set.add(item));
      this.fieldNames.forEach((item) => set.add(item));
      return Array.from(set);
    }
  },
  mounted() {
    this.loadFieldNames();
  },
  methods: {
    headerCellStyle() {
      return { textAlign: "center", background: "#f7fafe" };
    },
    getTextareaEl() {
      const input = this.$refs.sqlInput;
      if (!input) return null;
      return input.$el.querySelector("textarea");
    },
    loadFieldNames() {
      executeSql({ sql: "SELECT * FROM events LIMIT 0", maxRows: 1 })
        .then((res) => {
          const data = res.data || {};
          this.fieldNames = data.columns || [];
        })
        .catch(() => {
          this.fieldNames = [];
        });
    },
    closeSuggestions() {
      this.suggestions = [];
      this.activeSuggestionIndex = 0;
    },
    updateSuggestions() {
      const el = this.getTextareaEl();
      const cursor = el ? el.selectionStart : this.sql.length;
      const before = this.sql.slice(0, cursor);
      const match = before.match(/([A-Za-z0-9_$]+)$/);
      if (!match) {
        this.closeSuggestions();
        return;
      }
      const prefix = match[1];
      const lower = prefix.toLowerCase();
      this.suggestions = this.candidates
        .filter((item) => item.toLowerCase().indexOf(lower) >= 0)
        .slice(0, 50);
      this.activeSuggestionIndex = 0;
    },
    handleSqlInput() {
      this.updateSuggestions();
    },
    handleSqlClick() {
      this.updateSuggestions();
    },
    handleSqlKeydown(event) {
      if (!this.suggestions.length) return;
      if (event.key === "ArrowDown") {
        event.preventDefault();
        this.activeSuggestionIndex = (this.activeSuggestionIndex + 1) % this.suggestions.length;
      } else if (event.key === "ArrowUp") {
        event.preventDefault();
        this.activeSuggestionIndex =
          (this.activeSuggestionIndex - 1 + this.suggestions.length) % this.suggestions.length;
      } else if (event.key === "Enter" || event.key === "Tab") {
        event.preventDefault();
        this.applySuggestion(this.suggestions[this.activeSuggestionIndex]);
      } else if (event.key === "Escape") {
        event.preventDefault();
        this.closeSuggestions();
      }
    },
    applySuggestion(item) {
      const el = this.getTextareaEl();
      const cursor = el ? el.selectionStart : this.sql.length;
      const before = this.sql.slice(0, cursor);
      const match = before.match(/([A-Za-z0-9_$]+)$/);
      const start = match ? cursor - match[1].length : cursor;
      this.sql = this.sql.slice(0, start) + item + this.sql.slice(cursor);
      this.closeSuggestions();
      this.$nextTick(() => {
        if (el) {
          const pos = start + item.length;
          el.focus();
          el.setSelectionRange(pos, pos);
        }
      });
    },
    loadRecent() {
      this.sql = RECENT_SQL;
      this.closeSuggestions();
    },
    readStore(key) {
      try {
        const raw = localStorage.getItem(key);
        const list = raw ? JSON.parse(raw) : [];
        return Array.isArray(list) ? list : [];
      } catch (e) {
        return [];
      }
    },
    writeStore(key, list) {
      localStorage.setItem(key, JSON.stringify(list.slice(0, MAX_STORE)));
    },
    addToStore(key, sql) {
      const text = (sql || "").trim();
      if (!text) return;
      const list = this.readStore(key).filter((item) => item.sql !== text);
      list.unshift({ id: Date.now() + "-" + Math.random().toString(36).slice(2, 7), sql: text, time: Date.now() });
      this.writeStore(key, list);
    },
    saveCurrent() {
      if (!this.sql || !this.sql.trim()) {
        this.$message.warning("请先输入 SQL");
        return;
      }
      this.addToStore(SAVED_KEY, this.sql);
      this.$message.success("已保存到“保存的查询”（最多100条）");
    },
    openHistory() {
      this.historyList = this.readStore(HISTORY_KEY);
      this.historyVisible = true;
    },
    openSaved() {
      this.savedList = this.readStore(SAVED_KEY);
      this.savedVisible = true;
    },
    applyQuery(item) {
      this.sql = item.sql;
      this.closeSuggestions();
      this.historyVisible = false;
      this.savedVisible = false;
      this.$message.success("已填入 SQL 输入框");
    },
    formatTime(ts) {
      if (!ts) return "";
      return new Date(ts).toLocaleString("zh-CN", { hour12: false });
    },
    clearStore(type) {
      const key = type === "history" ? HISTORY_KEY : SAVED_KEY;
      const label = type === "history" ? "历史查询" : "保存的查询";
      this.$confirm("确定清空" + label + "吗？", "提示", { type: "warning" })
        .then(() => {
          localStorage.removeItem(key);
          if (type === "history") {
            this.historyList = [];
          } else {
            this.savedList = [];
          }
          this.$message.success("已清空");
        })
        .catch(() => {});
    },
    clear() {
      this.sql = "";
      this.closeSuggestions();
      this.columns = [];
      this.rows = [];
      this.rowCount = 0;
      this.elapsedMs = 0;
      this.truncated = false;
      this.error = "";
      this.hasResult = false;
    },
    run() {
      this.closeSuggestions();
      if (!this.sql || !this.sql.trim()) {
        this.$message.warning("请输入 SQL 语句");
        return;
      }
      this.loading = true;
      this.error = "";
      executeSql({ sql: this.sql, maxRows: this.maxRows })
        .then((res) => {
          const data = res.data || {};
          this.columns = data.columns || [];
          this.rows = data.rows || [];
          this.rowCount = data.rowCount || 0;
          this.elapsedMs = data.elapsedMs || 0;
          this.truncated = !!data.truncated;
          this.hasResult = true;
          this.addToStore(HISTORY_KEY, this.sql);
          this.$message.success("查询完成");
        })
        .catch((err) => {
          this.error = err && err.message ? err.message : "查询失败";
        })
        .finally(() => {
          this.loading = false;
        });
    }
  }
};
</script>

<style scoped>
.sql-tip {
  margin-bottom: 15px;
}
.sql-input-wrap {
  position: relative;
}
.sql-suggestions {
  position: absolute;
  left: 0;
  right: 0;
  top: 100%;
  margin-top: 2px;
  max-height: 220px;
  overflow-y: auto;
  background: #fff;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  z-index: 20;
}
.sql-suggestion {
  padding: 6px 10px;
  cursor: pointer;
  font-family: monospace;
  font-size: 12px;
  color: #303133;
}
.sql-suggestion:hover,
.sql-suggestion.active {
  background: #ecf5ff;
  color: #409eff;
}
.sql-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}
.sql-shortcuts {
  margin-left: auto;
}
.sql-error {
  margin-top: 15px;
}
.sql-result {
  margin-top: 20px;
}
.sql-summary {
  margin-bottom: 10px;
  color: #606266;
  font-size: 13px;
}
.sql-truncated {
  color: #e6a23c;
}
.query-empty {
  color: #909399;
  text-align: center;
  padding: 30px 0;
}
.query-item {
  border: 1px solid #ebeef5;
  border-radius: 4px;
  padding: 10px 12px;
  margin-bottom: 10px;
  cursor: pointer;
}
.query-item:hover {
  background: #f5f7fa;
}
.query-time {
  color: #909399;
  font-size: 12px;
  margin-bottom: 6px;
}
.query-sql {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: monospace;
  font-size: 12px;
  color: #303133;
}
.query-footer {
  text-align: right;
}
</style>
