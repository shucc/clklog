# ClkLog 本机安装操作指南（macOS 原生，不用 Docker）

> 本文只记录“应该怎么做”，没有替你执行安装、建库、启动或构建命令。所有命令请在确认后自行逐条执行。
>
> 适用对象：当前这台 macOS 电脑（macOS 14.4.1，Apple Silicon），仓库位于
> `/Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog`，当前分支 `feature/develop_v1`，pom 版本 `1.3.1`。
>
> **前提：不用 Docker。** 数据库、缓存、Web 服务器全部以 macOS 原生进程安装；Java 和前端代码全部从本仓库编译，改完代码直接重启对应服务即可生效。

## 1. 资料来源与可信度说明

本指南依据以下材料整理：

1. 官网《源码安装-环境准备》：https://clklog.com/install/source/preparation.html
2. 官网《源码安装-常见问题》：https://clklog.com/install/source/notes.html
3. 本仓库代码：`api/`、`receiver/`、`manage/`、`init/`、`processing/`、`ui/` 下的 pom、application.yml、Dockerfile、SQL、脚本和 GitHub Actions。
4. Homebrew 公式的只读查询结果（用于确认 macOS 上实际可装的版本与路径）。

需要注意的两点：

- 官网《源码安装-部署》页面 https://clklog.com/install/source/deployment.html 本次访问未能取得内容，仓库内已有的 `docs/01-部署与运行手册.md`、`docs/README.md` 本次也未能读取。因此下文“源码直跑”部分是**依据代码反推**的步骤，建议与官网部署页交叉核对后再执行。
- 官网 preparation 页的组件版本与 macOS Homebrew 默认版本并不一致。本文优先给出**与官网一致的版本**（源码构建或官方二进制），并在表格里说明 Homebrew 默认版本的差异。

## 2. 当前电脑环境核对结果（只读检查）

| 项目 | 当前状态 | 对安装的影响 |
| --- | --- | --- |
| 系统 | macOS 14.4.1，Apple Silicon；Rosetta 已在运行 | 可运行 x86_64 的 JDK 8；其他组件优先用 arm64 原生版本 |
| Homebrew | 5.1.14，前缀 `/opt/homebrew` | 本文所有 brew 路径按此写；若你的机器是 Intel，前缀改成 `/usr/local` |
| JDK | 默认 `JBR 17.0.14`；已装 `AdoptOpenJDK 8 (x86_64)`：`/Library/Java/JavaVirtualMachines/adoptopenjdk-8.jdk/Contents/Home` | 构建和运行都要显式切到 JDK 8 |
| Maven | `mvn` 不存在 | `brew install maven` |
| Node / npm | `v22.22.2` / `10.9.7` | Vue CLI 4 + webpack 4 在 Node 22 下有风险；改用 `node@14`（brew 可装 14.18.3） |
| nvm | 未安装 | 不需要，直接用 brew 的 `node@14` |
| MySQL | 原生命令不存在；`mysql@8.4` 公式可装（8.4.13.1，keg-only） | 与官网 8.4 一致，需手动加 PATH |
| Redis | 原生命令不存在；brew 默认是 8.12.0 | 官网要 7.0.0，本文用源码包编 7.0.0 |
| ClickHouse | 原生命令不存在；brew cask 是 26.11.8.18 | 官网要 25.4.2.31，本文用 GitHub 上的 macOS arm64 官方二进制 |
| Nginx | 原生命令不存在；brew 是 1.31.10 | 官网写 1.18，反向代理功能兼容；brew 版默认监听 8080，正好不用 sudo |
| Zookeeper / Kafka / Flink | brew 分别是 3.10.0 / 4.4.0 / 2.3.0 | 与官网要求差异大；标准模式用官方 tarball 装 3.7.2 / 3.3.1 / 1.16.3 |
| 端口 80/3306/6379/8080/8123/9000/9527 等 | 检查时均未监听 | 当前可用；启动其他程序后请重新核对 |
| Git 子模块 | 无 `.gitmodules` | 不需要 `git submodule update` |

## 3. 版本选择与目录规划

| 组件 | 官网要求 | 本文采用 | 安装方式 |
| --- | --- | --- | --- |
| JDK | 1.8 | 已有的 AdoptOpenJDK 8 | 不用装，只设 `JAVA_HOME` |
| Maven | — | brew 最新版 | `brew install maven` |
| Node | >=8.9（CI 用 14） | 14.18.3 | `brew install node@14`，keg-only，手动加 PATH |
| MySQL | 8.4 | 8.4.13.1 | `brew install mysql@8.4` + `brew services` |
| Redis | 7.0.0 | 7.0.0 | 官方源码包 `make` 编译，不 `make install`，直接跑 `src/redis-server` |
| ClickHouse | 25.4.2.31 | 25.4.2.31 | GitHub release 的 `clickhouse-macos-aarch64` 单文件二进制 |
| Nginx | 1.18 | 1.31.x | brew + `brew services` |
| Zookeeper | 3.7.2 | 3.7.2 | 官方 tarball，仅标准模式需要 |
| Kafka | 2.12-3.3.1 | 2.12-3.3.1 | 官方 tarball，仅标准模式需要 |
| Flink | 组件表写 1.16.3（安装章节又写 1.14.6） | 1.16.3 | 官方 tarball；仓库 `processing/pom.xml` 是 1.16.1，见第 12 节 |

目录规划（不放在仓库里，避免污染 git 工作区）：

```bash
mkdir -p ~/clklog-services        # 第三方组件的数据、配置、日志
mkdir -p ~/clklog-run/{init,api,receiver,manage}   # 自己编译的 jar 与旁挂文件
```

## 4. 第 0 步：JDK 8 / Maven / Node 14

JDK 8 已存在，不需要安装。每个新开终端都先执行（或写入 `~/.zshrc` 持久化）：

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/adoptopenjdk-8.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
java -version        # 必须显示 1.8.x
```

安装 Maven 和 Node 14：

```bash
brew install maven
brew install node@14
export PATH="/opt/homebrew/opt/node@14/bin:$PATH"   # keg-only，必须手动加
node -v    # v14.18.3
npm -v
mvn -version
```

想持久化，把上面两行 `export` 追加到 `~/.zshrc`，然后 `source ~/.zshrc`。注意当前终端的 Node 22 会被 PATH 覆盖；如果某条命令仍显示 v22，说明 PATH 顺序不对。

## 5. 第 1 步：安装并初始化 MySQL 8.4

```bash
brew install mysql@8.4
brew services start mysql@8.4
export PATH="/opt/homebrew/opt/mysql@8.4/bin:$PATH"   # keg-only
mysql -u root -e "SELECT VERSION();"
```

初始化账号与库（SQL 文件来自本仓库）：

```bash
mysql -u root -e "ALTER USER 'root'@'localhost' IDENTIFIED BY 'Root@123456';"

mysql -u root -pRoot@123456 -e \
  "CREATE USER IF NOT EXISTS 'clklog'@'%' IDENTIFIED BY 'Clk@123456'; \
   GRANT ALL PRIVILEGES ON clklog.* TO 'clklog'@'%'; \
   FLUSH PRIVILEGES;"

mysql -u root -pRoot@123456 \
  < /Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog/init/scripts_init/mysql/mysql_clklog.sql

mysql -uclklog -pClk@123456 -e \
  "SHOW TABLES FROM clklog; SELECT project_name, token FROM clklog.tbl_project;"
```

说明：

- SQL 会建 `clklog` 库以及 `tbl_project`、`tbl_global_setting`、`tbl_api_key`、`tbl_project_stat`、`tbl_project_log_stat`、`sys_user`、`sys_userlogin` 等表，并预置项目 `clklogapp` 和管理员账号。官网文档给出的默认登录是 `admin / clklog`。
- 把查询到的 `token` 记下来，SDK/HTTP 上报要用。仓库 SQL 预置的 token 与官网 v1.4.1 文档示例不同，以你实际导入的库为准。
- 重复导入不会覆盖已有表，但会重复执行 `INSERT`；要重置需删库重建，属于破坏性操作，先备份。
- 常用运维：`brew services stop mysql@8.4` / `brew services restart mysql@8.4`。数据目录在 `/opt/homebrew/var/mysql`。

## 6. 第 2 步：安装 Redis 7.0.0（源码编译）

官网 preparation 页给出的编译方式在 macOS 上同样可用（`make`/`gcc` 来自 Xcode Command Line Tools；若未安装，先执行 `xcode-select --install`）：

```bash
cd ~/clklog-services
curl -LO https://download.redis.io/releases/redis-7.0.0.tar.gz
tar -xzf redis-7.0.0.tar.gz
cd redis-7.0.0

cd deps
make hiredis jemalloc linenoise lua geohash-int
cd ..
make -j$(sysctl -n hw.ncpu)
```

不做 `make install`，直接用编出来的二进制。写配置文件 `~/clklog-services/redis-7.0.0/redis.conf`：

```conf
bind 127.0.0.1
port 6379
daemonize yes
appendonly yes
dir /Users/chenchao/clklog-services/redis-7.0.0
logfile /Users/chenchao/clklog-services/redis-7.0.0/redis.log
```

启动与验证：

```bash
cd ~/clklog-services/redis-7.0.0
./src/redis-server ./redis.conf
./src/redis-cli ping       # PONG
```

停止：`./src/redis-cli shutdown`。官网 preparation 页建议 `protected-mode no`、`daemonize yes`、`appendonly yes`；本机只监听 127.0.0.1，保持 `protected-mode yes` 更安全，如需改为 `no` 请自行评估。

## 7. 第 3 步：安装 ClickHouse 25.4.2.31（官方 macOS 二进制）

下载官方 release 的 arm64 单文件二进制（已验证地址可用）：

```bash
mkdir -p ~/clklog-services/clickhouse/{bin,conf,data,log}
curl -LO https://github.com/ClickHouse/ClickHouse/releases/download/v25.4.2.31-stable/clickhouse-macos-aarch64
chmod +x clickhouse-macos-aarch64
mv clickhouse-macos-aarch64 ~/clklog-services/clickhouse/bin/clickhouse
```

在 `~/clklog-services/clickhouse/conf/config.xml` 写入最小配置（路径按你的实际目录调整）：

```xml
<clickhouse>
    <logger>
        <level>information</level>
        <log>/Users/chenchao/clklog-services/clickhouse/log/server.log</log>
        <errorlog>/Users/chenchao/clklog-services/clickhouse/log/error.log</errorlog>
    </logger>
    <listen_host>127.0.0.1</listen_host>
    <http_port>8123</http_port>
    <tcp_port>9000</tcp_port>
    <path>/Users/chenchao/clklog-services/clickhouse/data/</path>
    <tmp_path>/Users/chenchao/clklog-services/clickhouse/data/tmp/</tmp_path>
    <user_files_path>/Users/chenchao/clklog-services/clickhouse/data/user_files/</user_files_path>
    <users_config>users.xml</users_config>
    <default_profile>default</default_profile>
    <default_database>default</default_database>
    <timezone>Asia/Shanghai</timezone>
    <mlock_executable>false</mlock_executable>
</clickhouse>
```

同目录 `users.xml`：

```xml
<clickhouse>
    <profiles>
        <default/>
    </profiles>
    <users>
        <default>
            <password></password>
            <networks><ip>::/0</ip></networks>
            <profile>default</profile>
            <quota>default</quota>
        </default>
    </users>
    <quotas>
        <default/>
    </quotas>
</clickhouse>
```

启动与验证：

```bash
cd ~/clklog-services/clickhouse
./bin/clickhouse server --config-file=./conf/config.xml > ./log/stdout.log 2>&1 &
./bin/clickhouse client --query "SELECT version()"
curl http://127.0.0.1:8123/ping     # Ok.
```

本机开发用空密码最省事，后续导出环境变量时 `clickhouse_pass` 设为空字符串即可。若要设密码（对应官网 preparation 页的 `123456` 示例），把 `users.xml` 里 `<password></password>` 改成 `<password>123456</password>`，重启 ClickHouse，并把 `clickhouse_pass` 改成 `123456`。

停止：`pgrep -fl 'clickhouse server'` 找到 PID 后 `kill <pid>`。

如果不想写配置，也可以 `brew install clickhouse` 装 brew cask（当前 26.11.8.18），但它不是官网要求的 25.4.2.31，版本差异自行承担。

## 8. 第 4 步：Nginx 反向代理

```bash
brew install nginx
brew services start nginx
```

Homebrew 版 nginx 默认端口就是 8080（不用 sudo），并会自动加载 `/opt/homebrew/etc/nginx/servers/` 下的配置。新建 `/opt/homebrew/etc/nginx/servers/clklog.conf`：

```nginx
server {
    listen 8080;
    server_name _;

    # 埋点上报路径。注意 ^~ 必须放在 /api/ 前面，否则会被 /api/ 截走
    location ^~ /receiver/ {
        client_max_body_size 4m;
        large_client_header_buffers 4 32k;
        proxy_pass http://127.0.0.1:18084/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }

    # 统计分析 API
    location /api/ {
        proxy_pass http://127.0.0.1:18083/;
        proxy_set_header Host $host;
    }

    # 管理后台 API（登录接口 /auth/login）
    location /manage/ {
        proxy_pass http://127.0.0.1:18082/;
        proxy_set_header Host $host;
    }

    # 前端静态产物
    location / {
        root /Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog/ui/dist;
        try_files $uri $uri/ /index.html;
    }
}
```

`proxy_pass` 末尾的 `/` 会去掉 location 前缀：`/api/xxx` → 后端 `/xxx`。后端接口本身不带 `/api` 前缀，这样配置才对。`client_max_body_size 4m` 对应 receiver 的 `max-request-size: 2097152`（2MB），nginx 默认 1m 会提前拒收大上报；`large_client_header_buffers` 用于带长查询串的上报请求。

校验并加载：

```bash
nginx -t
brew services restart nginx
```

## 9. 第 5 步：编译并准备运行目录

编译方法见《05-源码编译打包与发布指南》。编译完成后，把 jar 和旁挂文件放进运行目录：

```bash
cd /Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog

# init：读 user.dir/scripts/*.sql
cp init/target/clklog-init-1.3.1.jar ~/clklog-run/init/
cp -R init/scripts ~/clklog-run/init/scripts

# api：读 user.dir/sql/trend_prediction_for_in_dates.sql（GB2312）
cp api/target/clklog-api-1.3.1.jar ~/clklog-run/api/
mkdir -p ~/clklog-run/api/sql
cp api/sql/*.sql ~/clklog-run/api/sql/

# receiver：读 user.dir/iplib/*.BIN 和 project-setting.json
cp receiver/target/clklog-receiver-1.3.1.jar ~/clklog-run/receiver/
cp -R receiver/iplib ~/clklog-run/receiver/iplib
cp receiver/project-setting.json ~/clklog-run/receiver/

# manage：读 user.dir/setting/*-eng-chs-map.txt
cp manage/target/clklog-manage-1.3.1.jar ~/clklog-run/manage/
cp -R manage/setting ~/clklog-run/manage/setting
```

这些目录不能省：代码里分别用 `user.dir + "/scripts"`、`"/sql"`、`"/iplib"`、`"/setting"` 定位文件；`api` 还会在 `user.dir/setting/profile.json` 自动写入客户端 ID，该目录必须可写。

## 10. 第 6 步：配置环境变量

application.yml 里是小写的 `${clickhouse_host}` 这类占位符，macOS 环境变量区分大小写，必须原样导出。建议写入 `~/.zshrc`：

```bash
export clickhouse_host=127.0.0.1
export clickhouse_port=8123
export clickhouse_user=default
export clickhouse_pass=''
export redis_host=127.0.0.1
export redis_port=6379
export mysql_host=127.0.0.1
export mysql_port=3306
export mysql_user=clklog
export mysql_pass='Clk@123456'
export token_secret='请改成一串随机长字符串'
export SPRING_SECURITY_USER_NAME=admin
export SPRING_SECURITY_USER_PASSWORD='请改成密码'
```

说明：

- `token_secret` 是 api/manage 签发 JWT 的密钥；改了会让旧 token 失效。
- `api`、`manage` 的 yml 里有 `spring.config.import: optional:dev.yml`。也可以不改环境变量，而在打包前于 `src/main/resources/dev.yml` 写同名键，但那样配置会被打进 jar。
- `SPRING_KAFKA_BOOTSTRAP_SERVERS` 只有走标准模式（receiver 关闭简单版本）时才需要。

## 11. 第 7 步：按顺序启动后端服务

四个 yml 都写死 `server.port: 8080`，同机运行必须覆盖端口。这里分配：init 18081、manage 18082、api 18083、receiver 18084。

```bash
# 1) init：建 ClickHouse 库表；日志看到初始化完成后可停掉
cd ~/clklog-run/init
java -jar clklog-init-1.3.1.jar --server.port=18081 > init.log 2>&1 &
tail -f init.log

# 2) manage：管理后台 API
cd ~/clklog-run/manage
java -jar clklog-manage-1.3.1.jar --server.port=18082 > manage.log 2>&1 &

# 3) api：统计分析 API
cd ~/clklog-run/api
java -jar clklog-api-1.3.1.jar --server.port=18083 > api.log 2>&1 &

# 4) receiver：埋点接收
cd ~/clklog-run/receiver
java -jar clklog-receiver-1.3.1.jar --server.port=18084 > receiver.log 2>&1 &
```

`init` 的 `InitProcessBoss` 启动后每 10 秒尝试一次 `initDb()`，成功后停止重试；`init.quartz-enabled: false`，不会常驻跑聚合任务。改了 `init/scripts/*.sql` 后重新跑一次 init（或手工执行对应 SQL）。

停止服务：`lsof -nP -iTCP:18081 -sTCP:LISTEN` 找 PID 后 `kill <pid>`，不要用 `kill -9` 除非卡死。

## 12. 第 8 步：前端

开发调试（不打包）：

1. 修改 `ui/vue.config.js`，把 `setProxy("dev")` 分支里的 `MANAGE`、`DEVAPI` 从 `http://YOUR_DOMAIN/...` 改成 `http://127.0.0.1:18082`、`http://127.0.0.1:18083`。
2. 执行：

   ```bash
   cd /Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog/ui
   export PATH="/opt/homebrew/opt/node@14/bin:$PATH"
   npm ci
   npm run dev -- --port 9527
   ```

3. 访问 `http://127.0.0.1:9527/`。

产线静态包（走 nginx）：

1. 改 `ui/public/config.js`：

   ```js
   window.globalConfig = {
     BASE_API: "http://127.0.0.1:8080/api",
     BASE_API_MANAGE: "http://127.0.0.1:8080/manage",
   };
   ```

2. `npm ci && npm run build`，产物在 `ui/dist/`。
3. 也可以构建后直接改 `dist/config.js`，不必重新构建。
4. 访问 `http://127.0.0.1:8080/`。

## 13. 第 9 步：验收清单

逐条确认，任一失败先停在当前步：

```bash
# 进程层
lsof -nP -iTCP:3306 -iTCP:6379 -iTCP:8123 -iTCP:8080 -iTCP:18081 -iTCP:18082 -iTCP:18083 -iTCP:18084 -sTCP:LISTEN

# 组件层
mysql -uclklog -pClk@123456 -e "SELECT COUNT(*) FROM clklog.tbl_project;"
~/clklog-services/redis-7.0.0/src/redis-cli ping
~/clklog-services/clickhouse/bin/clickhouse client --query "SELECT name FROM system.tables WHERE database='clklog' LIMIT 5"
nginx -t

# 服务层
curl -i http://127.0.0.1:18081/actuator/health
curl -i http://127.0.0.1:18082/actuator/health
curl -i http://127.0.0.1:18083/actuator/health
curl -i http://127.0.0.1:18084/actuator/health

# 页面与埋点
curl -i http://127.0.0.1:8080/
curl -i "http://127.0.0.1:8080/receiver/api/gp?project=clklogapp&token=<你查到的token>&event=test"
```

版本差异提醒：官网说统计接口文档在 `/api/doc.html`，但本仓库 1.3.1 的 `api/src/main/resources/application.yml` 明确关闭了 `springdoc.swagger-ui.enabled` 和 `api-docs.enabled`；源码直跑时不要以这个地址能否打开作为验收标准。

## 14. 第 10 步：标准模式（只有改 processing 时才需要）

标准模式链路：`receiver → Kafka → processing(Flink) → ClickHouse`。以下版本地址已验证可直接下载：

```bash
mkdir -p ~/clklog-services/standard && cd ~/clklog-services/standard
curl -O https://archive.apache.org/dist/zookeeper/zookeeper-3.7.2/apache-zookeeper-3.7.2-bin.tar.gz
curl -O https://archive.apache.org/dist/kafka/3.3.1/kafka_2.12-3.3.1.tgz
curl -O https://archive.apache.org/dist/flink/flink-1.16.3/flink-1.16.3-bin-scala_2.12.tgz
tar -xzf apache-zookeeper-3.7.2-bin.tar.gz
tar -xzf kafka_2.12-3.3.1.tgz
tar -xzf flink-1.16.3-bin-scala_2.12.tgz
```

要点：

1. Zookeeper：`cp apache-zookeeper-3.7.2-bin/conf/zoo_sample.cfg apache-zookeeper-3.7.2-bin/conf/zoo.cfg`，在 `zoo.cfg` 增加 `admin.serverPort=8887`（避免与 8080 冲突），设好 `dataDir`，然后 `./bin/zkServer.sh start`，用 `./bin/zkServer.sh status` 检查，失败看 `./logs`。
2. Kafka：改 `kafka_2.12-3.3.1/config/server.properties` 的 `log.dirs`（指向本机数据目录）和 `zookeeper.connect=127.0.0.1:2181`，然后 `./bin/kafka-server-start.sh -daemon config/server.properties`；用 `./bin/kafka-topics.sh --create --bootstrap-server 127.0.0.1:9092 --replication-factor 1 --partitions 1 --topic test` 验证。
3. 修改 `receiver/src/main/resources/application.yml` 的 `receiver.enable-simple-version: false`，重新打包 receiver，并导出 `SPRING_KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:9092`。
4. Flink：`cd flink-1.16.3 && ./bin/start-cluster.sh`，访问 `http://localhost:8081/` 检查。把 processing 的 `target/clklog-processing-1.3.1-jar-with-dependencies.jar` 放到 `lib/`，并把 `processing/src/main/resources/config.properties`、`project-setting.json`、`iplib/` 放到作业工作目录；代码用 `user.dir + config.properties` 读配置。用 `./bin/flink run <jar>` 提交，作业入口是 `com.zcunsoft.clklog.analysis.entry.JieXiJson`。
5. 版本注意：官网 preparation 页组件表写 Flink 1.16.3，但安装小节写的是 1.14.6；仓库 `processing/pom.xml` 写 `flink.version=1.16.1`，且 flink 依赖是 `provided`。请以作业能正常提交运行为准，不要只用 brew 的 Flink 2.3.0。

## 15. 常用运维命令

| 组件 | 启动 | 停止 |
| --- | --- | --- |
| MySQL | `brew services start mysql@8.4` | `brew services stop mysql@8.4` |
| Redis | `~/clklog-services/redis-7.0.0/src/redis-server ~/clklog-services/redis-7.0.0/redis.conf` | `~/clklog-services/redis-7.0.0/src/redis-cli shutdown` |
| ClickHouse | `cd ~/clklog-services/clickhouse && ./bin/clickhouse server --config-file=./conf/config.xml &` | `kill <pid>` |
| Nginx | `brew services start nginx` | `brew services stop nginx` |
| Zookeeper | `./bin/zkServer.sh start` | `./bin/zkServer.sh stop` |
| Kafka | `./bin/kafka-server-start.sh -daemon config/server.properties` | `./bin/kafka-server-stop.sh` |
| Flink | `./bin/start-cluster.sh` | `./bin/stop-cluster.sh` |
| Java 服务 | `cd ~/clklog-run/<模块> && java -jar ... --server.port=... &` | `lsof -iTCP:<port> -sTCP:LISTEN` 找 PID 后 `kill` |

## 16. 常见问题

| 现象 | 处理 |
| --- | --- |
| `mysql` / `node` 命令还是旧版本 | `mysql@8.4`、`node@14` 是 keg-only，检查 `~/.zshrc` 里的 PATH 顺序 |
| 启动 Java 报 `Could not resolve placeholder 'clickhouse_host'` | 变量名大小写不对，或没 `source ~/.zshrc`；必须是小写 `clickhouse_host` |
| 四个服务都报 8080 被占用 | 必须按第 11 节用 `--server.port` 分开端口 |
| init 找不到 `init.sql` | 工作目录不对；必须 `cd ~/clklog-run/init` 再启动，或检查 `user.dir/scripts/` |
| receiver IP 库找不到 | 检查 `receiver/iplib/` 两个 `.BIN` 文件，或配置 `receiver.resource-path` |
| 前端登录页空白/接口 404 | `ui/public/config.js` 的 BASE_API 与 nginx 的 `/api/`、`/manage/` 映射不匹配 |
| Node 22 构建 UI 报 `error:0308010C:digital envelope routines::unsupported` | 切到 node@14；临时方案 `export NODE_OPTIONS=--openssl-legacy-provider` |
| nginx 报 413 / 上报失败 | 加大 `client_max_body_size`；长查询串再加大 `large_client_header_buffers` |
| ClickHouse 启动失败 | 检查 `config.xml` 里的路径是否存在、是否有写权限，看 `log/error.log` |
| 想彻底重置 | 停服务 → 删 MySQL 库、ClickHouse data 目录、Redis 数据文件 → 重新初始化；这是破坏性操作，先备份 |

## 17. 合规提醒

仓库 README 明确：社区版采用 AGPL v3.0。若你修改源码后把服务提供给第三方，需履行对应开源义务；闭源商用需购买商业授权。仅本机自用不涉及分发，一般不受该条款约束。
