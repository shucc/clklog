# ClkLog Docker 方式二次开发与发布指南（重点：只改前端 UI）

> 本文只写操作说明，没有替你执行任何下载、构建、启动或推送命令。
>
> 适用场景：先用官方 Docker Compose 把整套 ClkLog 跑起来，然后只修改本仓库的前端（`ui/`），把自己的前端替换进去，最后发布到另一台机器。

## 0. 先记住一句话

官方那套 compose 是“整套机器”，你改的前端只是“屏幕”。大多数前端改动**不需要动后端、不需要动数据库**，只要把“屏幕”换成你自己的就行。

需要提前知道的两件事：

1. 官网 Docker 快速模式当前发布包是 `v1.4.1`，本仓库 pom 版本是 `1.3.1`。如果新功能调用的后端接口在官方版本里不存在，就必须连后端一起换；本文先按“只改 UI、后端接口兼容”来讲。
2. 仓库里的 `ui/Dockerfile` 只有 5 行：`FROM nginx:1.29-alpine`、`ARG HTML_DIR`、`COPY ${HTML_DIR} /usr/share/nginx/html`。它**不会在容器里编译源码**，只是把你已经构建好的 `ui/dist/` 拷进 nginx 镜像。所以“改完代码”必须先在本机 `npm run build`。

## 1. 本机准备

- Docker Desktop 已安装，且 `docker info` 能正常返回。当前这台机器 Docker CLI 是 29.2.1、Compose 是 v5.0.2，但 daemon 默认没启动，先打开 Docker Desktop。
- Node 用 14（brew 的 `node@14` 是 keg-only，要手动加 PATH）。当前本机默认 Node 22，构建 Vue CLI 4 可能报 OpenSSL 错误。
- 本仓库路径：`/Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog`。

## 2. 第一步：把官方那套原封不动跑起来

按官网 Docker 快速模式：

```bash
curl -L -O https://github.com/clklog/clklog/releases/download/v1.4.1/clklog-docker-compose-v1.4.1.tar.gz
tar -zxvf clklog-docker-compose-v1.4.1.tar.gz
cd clklog-docker-compose
```

初始化目录（官网原命令，macOS 上 `chown` 可能需要 `sudo`）：

```bash
mkdir -p clklog_dc_data/redis
chown 999 clklog_dc_data/redis
mkdir -p clklog_dc_data/processing/checkpoints
chown 9999 clklog_dc_data/processing/checkpoints
chgrp 9999 clklog_dc_data/processing/checkpoints
mkdir -p clklog_dc_data/zookeeper
chown 1001 clklog_dc_data/zookeeper
chgrp 1001 clklog_dc_data/zookeeper
mkdir -p clklog_dc_data/kafka
chown 1001 clklog_dc_data/kafka
chgrp 1001 clklog_dc_data/kafka
```

启动并验证：

```bash
docker compose -f docker-compose-clklog-simple.yml up -d
docker compose -f docker-compose-clklog-simple.yml ps -a
docker compose -f docker-compose-clklog-simple.yml logs -f
```

访问 `http://localhost/`，默认账号/密码 `admin / clklog`。能登录就说明官方底座已经好了，**此时不要改任何东西**。

常用运维：

```bash
docker compose -f docker-compose-clklog-simple.yml down      # 停，但保留数据
docker compose -f docker-compose-clklog-simple.yml down -v   # 停并删数据卷，破坏性操作
```

如果 80 端口被占用，改 compose 里前端服务的宿主端口映射，不要用 sudo 硬跑。

## 3. 第二步：改前端代码

只改 `ui/` 目录。常见改动：

- 新增页面/功能：`ui/src/**`
- 改后端地址：`ui/public/config.js`

`config.js` 内容形如：

```js
window.globalConfig = {
  BASE_API: "http://YOUR_DOMAIN/api",
  BASE_API_MANAGE: "http://YOUR_DOMAIN/manage",
};
```

本机连官方 compose 时，如果官方前端占用 80，且你用别的端口看自己的前端，`YOUR_DOMAIN` 要写成浏览器能访问到的后端地址。注意：**写在 `config.js` 里的 `localhost` 指的是访问者的浏览器所在机器**，不是服务器；部署到别的机器时要改成那台机器的域名或 IP，或者用第 8 节的挂载覆盖办法。

`ui/vue.config.js` 里的 `setProxy("dev")` 是开发环境代理，硬编码了 `http://YOUR_DOMAIN/...`，只有 `npm run dev` 时有用；产线构建走的是 `config.js`。

## 4. 第三步：在本机构建 dist

```bash
cd /Users/chenchao/Desktop/WorkSpace/JavaSpace/clklog/ui
export PATH="/opt/homebrew/opt/node@14/bin:$PATH"
npm ci
npm run build
ls -lh dist/index.html dist/config.js
```

`ui/dist/` 就是你要交付的前端产物。这一步必须在改完代码后重新执行，否则后面打出来的镜像还是旧页面。

## 5. 第四步：先临时验证，不替换官方前端

在真正换掉官方前端之前，建议先单独起一个 nginx 容器挂你的 `dist`，看效果：

```bash
docker run -d --name clklog-ui-dev -p 8081:80 \
  -v "$PWD/dist:/usr/share/nginx/html:ro" nginx:1.29-alpine
```

打开 `http://localhost:8081/`。后端还是官方那套，页面是你改过的。

这种挂目录的方式改起来最快：改代码 → 重新 `npm run build` → 刷新浏览器即可，不用重新打镜像。确认没问题后：

```bash
docker rm -f clklog-ui-dev
```

## 6. 第五步：把你的前端打成自己的镜像

在 `ui/` 目录下执行：

```bash
docker build --build-arg HTML_DIR=dist -t clklog-ui:local .
```

解释一下这条命令：

- `.` 是构建上下文，就是 `ui/` 目录；
- `HTML_DIR=dist` 是相对这个目录解析的；
- Dockerfile 会把 `dist/` 里的文件拷到镜像的 `/usr/share/nginx/html`；
- nginx 镜像内部监听 **80** 端口，不是 8080。

验证镜像：

```bash
docker images clklog-ui:local
docker run -d --name clklog-ui-test -p 8082:80 clklog-ui:local
```

打开 `http://localhost:8082/` 再确认一次，然后可以删掉这个测试容器：

```bash
docker rm -f clklog-ui-test
```

## 7. 第六步：替换 compose 里的前端服务

打开 `clklog-docker-compose/docker-compose-clklog-simple.yml`，找到前端那个 service（服务名以文件实际内容为准，通常是 `ui` 或 `frontend`），把它的 `image` 改成：

```yaml
image: clklog-ui:local
```

然后：

```bash
docker compose -f docker-compose-clklog-simple.yml up -d
```

Compose 只会重建前端这一个容器，MySQL、ClickHouse、Redis、api、receiver 都不动。打开 `http://localhost/` 应该看到你的新前端。

想回退官方前端，把 `image` 改回原值，再 `up -d` 即可。

## 8. 第七步：发布到另一台机器

### 8.1 把镜像推到仓库

```bash
docker login                       # Docker Hub；私有仓库写 docker login <仓库地址>
docker tag clklog-ui:local 你的账号/clklog-ui:v1
docker push 你的账号/clklog-ui:v1
```

注意用你自己的账号或私有仓库命名空间，不要用官方的 `zcunsoft/`。没改过的后端继续用官方镜像，不用推。

如果后端也改了，同理：每个改过的模块都 `docker build --build-arg JAR_FILE=...` → `docker tag` → `docker push`，再把 compose 里对应服务的 image 换成你的。命令见《05-源码编译打包与发布指南》第 3~5 节。

### 8.2 目标机器准备

1. 装好 Docker 和 Docker Compose，并启动 daemon。
2. 从官方包里拷这三样到目标机：
   - `docker-compose-clklog-simple.yml`
   - `.env`（里面有 `MYSQL_ROOT_PASSWORD`、`CK_USER_PWD`）
   - `clklog_dc_config/`（ClickHouse 用户密码等配置）
3. 按第 2 节的目录初始化命令建好 `clklog_dc_data/` 及属主。
4. 把 compose 里前端服务的 `image` 改成 `你的账号/clklog-ui:v1`。
5. 启动：

   ```bash
   docker compose -f docker-compose-clklog-simple.yml pull
   docker compose -f docker-compose-clklog-simple.yml up -d
   ```

6. 访问目标机 IP 或域名验证。

### 8.3 数据怎么办

镜像里**没有数据库数据**，数据在 `clklog_dc_data/` 目录里。

- 新环境：不用搬数据，按官方流程初始化，重新埋点上报即可。
- 要保留旧数据：用 MySQL dump / ClickHouse 备份恢复，或者停服后整目录拷 `clklog_dc_data/`。注意属主 uid（redis 999、clickhouse 9999、zk/kafka 1001），直接拷过去经常因权限起不来。开发测试环境建议直接重来。

### 8.4 一个镜像适配多个环境

前端 API 地址在构建时写进了 `dist/config.js`。目标机器域名和本机不同时，两种办法：

- 改 `config.js` 后重新 `npm run build` + 重新打镜像；
- 更推荐：在 compose 的前端服务里挂一个目标机专用的 `config.js` 覆盖它，这样同一个镜像可以到处用：

  ```yaml
  volumes:
    - ./config.js:/usr/share/nginx/html/config.js:ro
  ```

  宿主 `./config.js` 里写目标机的真实地址，例如 `http://目标机域名/api`。

### 8.5 没有镜像仓库怎么办

用文件搬运：

```bash
docker save -o clklog-ui-v1.tar 你的账号/clklog-ui:v1
# 把 tar 拷到目标机
docker load -i clklog-ui-v1.tar
```

然后照常改 compose 的 `image`、`up -d`。多个镜像就打多个 tar。

## 9. 常见问题

| 现象 | 处理 |
| --- | --- |
| `docker info` 连不上 | 打开 Docker Desktop，等 daemon 就绪 |
| 镜像里还是旧页面 | 改完源码忘了 `npm run build`，或者 `docker build` 时不在 `ui/` 目录 |
| Node 22 构建报 `ERR_OSSL_EVP_UNSUPPORTED` | 用 `node@14`，或临时 `export NODE_OPTIONS=--openssl-legacy-provider` |
| 自己的前端起在 8081，但页面接口 404 | `config.js` 里的地址不对；注意 `localhost` 指浏览器所在机器 |
| 替换前端后其他服务也重启了 | 检查 compose 改动是否误改了别的服务；正常只重建前端一个 |
| 80 端口被占用 | 改 compose 里前端的宿主端口映射，别用 sudo |
| 目标机起不来，报权限错 | 检查 `clklog_dc_data/` 各子目录属主 uid |
| 新功能调用后端接口报 404 | 官方 v1.4.1 后端可能没有该接口，需要连后端镜像一起换成你自己构建的 |
| `doc.html` 打开后报“Knife4j文档请求异常” | 本机实测的两个原因：①api 镜像默认关闭 springdoc，需在 api 服务 environment 加 `SPRINGDOC_API_DOCS_ENABLED=true` 和 `SPRINGDOC_SWAGGER_UI_ENABLED=true` 并重建容器；②manage 的网关 `/manage/v3/` 规则原本代理到后端 `/manage/v3/`，应改成代理到 `/api/v3/`，改完 `docker compose restart gateway`。改完用浏览器强刷（Cmd+Shift+R）清掉前端缓存。 |
| 手机/局域网设备访问 `http://Mac的IP/` 不通 | 本机 Docker Desktop 的 80 端口只监听在 IPv6 通配地址，IPv4 局域网访问会连接重置。解决：在 gateway 的 ports 下再加一条显式 IPv4 映射，例如 `192.168.72.110:8080:80`，重建 gateway 后用 `http://192.168.72.110:8080/receiver/api/gp?project=...&token=...` 上报；`localhost:80` 仍可用。IP 变了要同步改这条映射。 |
| 在后台“密钥管理”生成的 `clk_xxx` 能不能用于埋点 | 不能。那是查询/分析 API 的 API Key；埋点上报要用“项目管理”里项目的 `token`，地址形如 `/receiver/api/gp?project=clklogapp&token=<项目token>`。token 不能省，否则返回 success 但 ClickHouse 不入库。 |

## 10. 两种改动范围怎么选

| 你改了什么 | 要做什么 |
| --- | --- |
| 只改 `ui/src/**`、`ui/public/config.js` | 按本文第 3~7 步，只换前端镜像 |
| 改了 `api`/`receiver`/`manage`/`init` | 先按《05》文档构建 jar，再 `docker build --build-arg JAR_FILE=...` 打对应镜像，compose 里换对应 image |
| 改了 `processing` | 用 Flink 作业包替换，不走前端这套流程，见《04》文档第 14 节 |
| 改了数据库表结构 | 镜像不携带数据，需在目标库执行迁移 SQL |
