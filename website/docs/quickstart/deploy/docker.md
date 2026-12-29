# Docker 部署与本地源码构建

本文保留使用官方镜像部署的方式，并提供在本机编译源码、构建 AMD64 或 ARM64 本地镜像的完整操作。使用已发布的官方镜像无需先编译源码。

本地同时部署 MySQL、ZooKeeper、Taier 和可选独立前端，推荐完成第 2.1～2.3 节编译后，直接使用第 6 节 docker-compose.local.yml 一条命令构建并启动，无需合并为 taier-all 镜像，也无需逐个执行 docker build/docker run。

## 使用官方 Taier 镜像

仅使用 Taier 镜像时，确保以下外部依赖服务正常：

- ZooKeeper 可连接。
- MySQL 已初始化对应版本的 [Taier 初始数据](https://github.com/DTStack/Taier/blob/master/sql/init.sql)。已有数据库升级应使用增量 SQL，不要重新导入初始化 SQL。

获取官方镜像：

~~~bash
docker pull zcswl7961/taier:latest
~~~

后续将通过 Docker Hub 提供更新后的 zcswl7961/taier:latest 镜像(需要说明：历史 dtopensource/taier:latest 目前不维护，无法推动最新的镜像进去，建议可以使用zcswl7961/taier:latest，个人站点维护)。本地源码的双架构构建能力不等于远端 latest 已完成双架构发布；实际可用平台以该标签发布的 manifest 为准：

~~~bash
docker buildx imagetools inspect zcswl7961/taier:latest
~~~

先按实际环境设置 ZK_HOST、MYSQL_HOST、DB_ROOT、DB_PASSWORD 变量，再启动 Web 容器。示例 ZooKeeper 端口为 2181，MySQL 端口为 3306，按实际环境调整：

~~~bash
docker run -d \
  --name taier \
  --restart unless-stopped \
  -p 8090:8090 \
  --env ZK_HOST="${ZK_HOST}" \
  --env ZK_PORT=2181 \
  --env DB_HOST="${MYSQL_HOST}" \
  --env DB_PORT=3306 \
  --env DB_ROOT="${DB_ROOT}" \
  --env DB_PASSWORD="${DB_PASSWORD}" \
  dtopensource/taier:latest

docker logs --tail 200 -f taier
~~~

这里 MYSQL_HOST 是宿主机终端变量名，通过 --env DB_HOST 传入容器。四个变量都需正确设置；地址应从容器内可达。官方镜像启动成功后访问 http://localhost:8090/taier/，远程访问替换为 Docker 宿主机 IP。

### 使用官方镜像的 Compose 方式

仓库根目录 docker-compose.yml 继续保留，Taier 服务默认使用 dtopensource/taier:latest。当前 Compose 会挂载 sql/init.sql、sql/utf8mb4.cnf，因此需要完整仓库目录，不能只下载单个 Compose 文件。

~~~bash
docker compose -f docker-compose.yml config --quiet
docker compose -f docker-compose.yml up -d taier-db taier-zk
docker compose -f docker-compose.yml logs -f taier-db
~~~

确认数据库初始化完成、ZooKeeper 就绪后，退出日志跟踪并启动 Taier：

~~~bash
docker compose -f docker-compose.yml up -d taier
docker compose -f docker-compose.yml logs -f taier
~~~

该示例使用仓库中的默认连接配置；需持久化数据和控制初始化顺序时，可参考第 6 节本地镜像 Compose 示例。两种方案不要同时占用同一端口或容器名。

以下第 1～7 节介绍本地源码构建，操作流程为：准备本机编译工具 → 编译前端 → 打包后端和插件 → 选择镜像架构 → 构建本地镜像 → 启动验证。命令使用 Bash，从仓库根目录执行；Zsh 用户可先进入 Bash。本地构建无需登录或推送 Docker Hub；发布镜像参见[个人镜像发布文档](./docker-hub.md)。

## 1. 环境和架构

### 1.1 编译环境

| 工具 | 本文使用的版本 | 用途 |
| --- | --- | --- |
| JDK | 8 | 编译 Java/Scala 后端和插件 |
| Maven | 3.x | 后端构建，示例环境使用 3.9.8 |
| Node.js | 16.20.2 | 编译前端，与当前项目兼容 |
| Yarn | 1.22.x | 使用 yarn.lock 安装依赖 |
| Docker | Engine 或 Desktop，包含 Buildx | 打包和运行 Linux 镜像 |
| Compose | v2，可选 | 使用 docker compose 管理服务 |

~~~bash
java -version
mvn -version
node --version
yarn --version
docker version
docker buildx version
docker info --format '{{.OSType}}/{{.Architecture}}'
~~~

以 mvn -version 显示的 Java 版本为准，应使用 JDK 8。Node 24 等较新版本不在当前前端的版本范围内。使用 nvm 的环境可执行：

~~~bash
nvm install 16.20.2
nvm use 16.20.2
~~~

nvm 为可选工具，没有安装时使用已有的 Node 版本管理工具。编译需访问 Maven/npm 仓库，镜像构建需访问基础镜像仓库。为编译和运行预留足够内存，Taier 示例 JVM 堆大小为 2 GB。

### 1.2 选择目标平台

| 本地运行环境 | Docker 平台 | 架构变量 |
| --- | --- | --- |
| Intel/AMD x86_64 Linux、Intel Mac | linux/amd64 | amd64 |
| ARM64 Linux、Apple Silicon Mac | linux/arm64 | arm64 |

在同一个终端选择以下一组变量：

~~~bash
# ARM64，例如 Apple Silicon Mac
export TAIER_ARCH=arm64
export TAIER_PLATFORM=linux/arm64
~~~

~~~bash
# AMD64，例如 Intel/AMD x86_64
export TAIER_ARCH=amd64
export TAIER_PLATFORM=linux/amd64
~~~

后续命令复用这两个变量。镜像标签里的 arm64、amd64 只是名称，真正决定目标架构的是 --platform。默认选择与本地 Docker 引擎一致的平台；在 ARM 上构建/运行 AMD64 属于跨架构操作，需要模拟器或对应的原生 builder，速度和可用性取决于构建环境。

## 2. 本机编译源码

已有源码时直接进入仓库根目录；新环境先获取源码，切换到需要构建的版本，并确认包含本文对应的 Dockerfile 和启动脚本修复。

~~~bash
git clone https://github.com/DTStack/Taier.git
cd Taier
~~~

### 2.1 编译前端

以下命令直接使用宿主机的 Node 和 Yarn：

~~~bash
cd taier-ui

export npm_config_registry=https://registry.npmmirror.com
yarn install --frozen-lockfile \
  --registry "$npm_config_registry" \
  --network-timeout 600000
yarn run build

test -f dist/index.html
cd ..
~~~

可以替换为当前网络可访问的 npm 私服。npm_config_registry 同时传给 esbuild 安装脚本启动的 npm 子进程，避免只改 Yarn 源后，该子进程仍访问不可达的源。

如果 node_modules 来自其他操作系统、架构或之前的 Linux 构建容器，先移到备份目录，再重新安装。不要将 macOS 的 node_modules 当作 Linux 镜像运行依赖；镜像使用编译后的 dist。不要通过 --ignore-scripts 跳过 esbuild 安装。

### 2.2 复制前端资源并编译后端

当前后端从 JAR 的静态资源提供页面，必须先复制前端资源，再执行 Maven：

~~~bash
mkdir -p taier-data-develop/src/main/resources/static
cp -a taier-ui/dist/. taier-data-develop/src/main/resources/static/

mvn clean package \
  -DskipTests \
  -Djacoco.skip=true \
  -T 1C \
  -pl taier-data-develop,taier-common,taier-worker/taier-worker-plugin,taier-datasource/taier-datasource-plugin \
  -am -amd
~~~

此命令不选择 taier-ui 模块，前端已在本机单独编译。这里的 Maven -amd 表示 also-make-dependents，与 CPU 的 AMD64 架构无关。

-DskipTests 用于生成部署包，不代表测试通过。-Djacoco.skip=true 配合 clean 避免将离线覆盖率插桩类带入部署包。Maven 依赖失败时先处理 settings.xml、网络或缺失驱动，确认 BUILD SUCCESS 后再继续。原有 node/yarn 自动下载编译脚本仍可用于其他场景，本文采用上述显式编译步骤。

### 2.3 检查产物

~~~bash
test -s lib/taier-data-develop-with-dependencies.jar
test -f taier-ui/dist/index.html
test -d datasource-plugins
test -d worker-plugins
test -d flinkconf
test -d sparkconf
~~~

插件目录还应包含本次构建生成的 JAR。前端变更后重新复制资源、打包后端，再构建镜像；只替换镜像里的 dist 不会更新后端 JAR 内嵌页面。

### 2.4 准备运行配置

仅使用第 6 节本地 Compose 时可跳过本节：Compose 会挂载专用的 docker/local/application.properties。以下针对单独使用 docker run 或发布镜像的场景。

构建镜像前，检查并调整 conf/application.properties，确保数据库和 ZooKeeper 使用环境变量占位符：

~~~properties
nodeZkAddress=${ZK_HOST}:${ZK_PORT}/taier

jdbc.driverClassName=com.mysql.jdbc.Driver
jdbc.url=jdbc:mysql://${DB_HOST}:${DB_PORT}/taier?characterEncoding=utf8&autoReconnect=true&tinyInt1isBit=false&serverTimezone=Asia/Shanghai&useSSL=false
jdbc.username=${DB_ROOT}
jdbc.password=${DB_PASSWORD}

server.tomcat.uri-encoding=UTF-8
server.port=8090
server.tomcat.basedir=/usr/taier/tmpSave
~~~

保留其他需要的业务配置，只调整对应属性。本文不直接覆盖你的本地调试配置文件，需在打包前完成此检查。

使用这份配置时，启动只需要传 ZK_HOST、DB_HOST 等环境变量，不需要 SPRING_APPLICATION_JSON。如果配置里仍写死 jdbc.url，单独传 DB_HOST 不会自动替换它。

配置由根目录 Dockerfile 复制进镜像，修改 conf 或 bin 后只需重建镜像，无需重新编译 Java。

## 3. 构建本地镜像

### 3.1 镜像和构建上下文

| 本地镜像标签 | 构建上下文 | 内容 |
| --- | --- | --- |
| taier:local-arm64 / local-amd64 | . | 后端、插件和内嵌页面 |
| taier-mysql:local-arm64 / local-amd64 | ./sql | MySQL 8.0 和初始化 SQL |
| taier-ui:local-arm64 / local-amd64 | ./taier-ui | 可选独立前端和 Nginx |

Taier 自身已提供页面，独立 taier-ui 为可选部署方式。根目录 Dockerfile 只打包产物，不会替你编译源码。

### 3.2 执行构建

确认第 1.2 节的变量已设置，在仓库根目录执行：

~~~bash
: "${TAIER_ARCH:?先按第 1.2 节设置架构}"
: "${TAIER_PLATFORM:?先按第 1.2 节设置平台}"

docker buildx build --platform "$TAIER_PLATFORM" --load \
  -t "taier:local-$TAIER_ARCH" .

docker buildx build --platform "$TAIER_PLATFORM" --load \
  -t "taier-mysql:local-$TAIER_ARCH" ./sql

# 可选：独立前端
docker buildx build --platform "$TAIER_PLATFORM" --load \
  -t "taier-ui:local-$TAIER_ARCH" ./taier-ui
~~~

--load 将单平台结果载入本机 Docker 镜像库，之后 docker run 可直接使用，不需要推送仓库。若分别构建两个架构，切换变量后重复本节，两个架构使用不同标签，不会互相覆盖。不要把本地单平台流程直接改成两个 --platform 配合 --load，传统镜像存储不支持这种加载方式；参见 [Docker 多平台构建说明](https://docs.docker.com/build/building/multi-platform/)。

### 3.3 验证架构

~~~bash
docker image inspect "taier:local-$TAIER_ARCH" \
  --format '{{.Os}}/{{.Architecture}}'
docker image inspect "taier-mysql:local-$TAIER_ARCH" \
  --format '{{.Os}}/{{.Architecture}}'
~~~

ARM64 应输出 linux/arm64，AMD64 应输出 linux/amd64。基础镜像、Java 字节码和静态页面可适配不同平台，不代表 Hadoop、压缩库及外挂 Flink/Spark/ChunJun 的本地依赖已验证兼容；最终仍需在对应架构上验证任务执行。

## 4. 使用 docker run 启动本地环境

本节启动 MySQL、ZooKeeper 和 Taier。如果已有外部数据库、ZooKeeper，跳到第 5 节；喜欢 Compose 的环境可直接采用第 6 节。

### 4.1 创建网络和持久化卷

同一终端执行，输入非空密码：

~~~bash
read -r -s -p 'MySQL password: ' TAIER_DB_PASSWORD
echo
export TAIER_DB_PASSWORD
: "${TAIER_DB_PASSWORD:?密码不能为空}"

docker network inspect taier-net >/dev/null 2>&1 || docker network create taier-net
docker volume create taier-mysql-data
docker volume create taier-zk-data
docker volume create taier-zk-datalog
docker volume create taier-logs
docker volume create taier-conf-path
~~~

复用已有数据库卷时，输入该数据库原来的密码。跨架构迁移或数据库升级需单独验证，不要直接假定旧数据卷可复用。

### 4.2 启动 MySQL

~~~bash
docker run -d \
  --name taier-db \
  --platform "$TAIER_PLATFORM" \
  --network taier-net \
  --restart unless-stopped \
  -e MYSQL_DATABASE=taier \
  -e MYSQL_ROOT_PASSWORD="$TAIER_DB_PASSWORD" \
  -e MYSQL_ROOT_HOST=% \
  -e TZ=Asia/Shanghai \
  --mount type=volume,src=taier-mysql-data,dst=/var/lib/mysql \
  --health-cmd='MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=TCP -h127.0.0.1 -uroot -e "SELECT 1"' \
  --health-interval=10s \
  --health-timeout=5s \
  --health-start-period=60s \
  --health-retries=30 \
  "taier-mysql:local-$TAIER_ARCH" \
  --default-authentication-plugin=mysql_native_password \
  --character-set-server=utf8mb4 \
  --collation-server=utf8mb4_unicode_ci

docker logs --tail 100 taier-db
docker inspect --format '{{.State.Health.Status}}' taier-db
~~~

等待 healthy 再继续。TCP 检查避免初始化临时服务器的 Unix socket 提前通过健康检查；还可以检查初始化表：

~~~bash
docker exec taier-db sh -c \
  'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=TCP -h127.0.0.1 -uroot -Dtaier -e "SHOW TABLES;"'
~~~

数据库端口不向宿主机映射。MYSQL_ROOT_HOST=% 用于本例中另一个容器连接；生产环境应配置单独账号。初始化 SQL 仅对空数据目录执行，重建镜像不会再次初始化已有数据卷。升级使用增量 SQL，不要重导包含 DROP TABLE 的 init.sql。参见 [MySQL 官方镜像说明](https://hub.docker.com/_/mysql)。

### 4.3 启动 ZooKeeper

~~~bash
docker run -d \
  --name taier-zk \
  --platform "$TAIER_PLATFORM" \
  --network taier-net \
  --restart unless-stopped \
  -e TZ=Asia/Shanghai \
  --mount type=volume,src=taier-zk-data,dst=/data \
  --mount type=volume,src=taier-zk-datalog,dst=/datalog \
  zookeeper:3.8

docker logs --tail 100 taier-zk
docker exec taier-zk zkServer.sh status
~~~

单节点正常启动通常显示 Mode: standalone。

### 4.4 启动 Taier

MySQL、ZooKeeper 就绪，且第 2.4 节环境变量占位配置已打入镜像后执行：

~~~bash
docker run -d \
  --name taier \
  --platform "$TAIER_PLATFORM" \
  --network taier-net \
  --restart unless-stopped \
  -p 8090:8090 \
  -e ZK_HOST=taier-zk \
  -e ZK_PORT=2181 \
  -e DB_HOST=taier-db \
  -e DB_PORT=3306 \
  -e DB_ROOT=root \
  -e DB_PASSWORD="$TAIER_DB_PASSWORD" \
  -e HO_HEAP_SIZE=2048m \
  -e TZ=Asia/Shanghai \
  --mount type=volume,src=taier-logs,dst=/usr/taier/logs \
  --mount type=volume,src=taier-conf-path,dst=/usr/taier/confPath \
  "taier:local-$TAIER_ARCH"

docker logs --tail 200 -f taier
~~~

使用镜像默认的工作目录和启动命令。更新后的 base.sh 会创建 logs、tmpSave，并使用绝对路径设置 JVM 临时目录和日志。HO_HEAP_SIZE 同时设置 Xms/Xmx，Docker 可用内存应大于堆大小。

访问 http://localhost:8090/taier/，远程访问替换为宿主机 IP。默认账号 admin@dtstack.com，密码 admin123；登录后修改密码，并参考[快速上手](../start.md)配置集群、绑定租户和验证任务。

### 4.5 可选：独立前端

后端容器已在 taier-net 中启动时：

~~~bash
docker run -d \
  --name taier-ui \
  --platform "$TAIER_PLATFORM" \
  --network taier-net \
  --restart unless-stopped \
  -p 8080:80 \
  -e TAIER_BACKEND=taier:8090 \
  "taier-ui:local-$TAIER_ARCH"

docker exec taier-ui nginx -t
curl -I http://127.0.0.1:8080/taier/
~~~

访问 http://localhost:8080/taier/。Nginx 托管页面，并将 /taier/api/ 原样转发到后端。TAIER_BACKEND 是容器可达的主机名和端口，不带 http://；后端重新创建导致 IP 变化时重启前端以重新解析。

## 5. 使用已有 MySQL 和 ZooKeeper

不需要启动第 4 节的 MySQL、ZooKeeper 容器。先确保外部 MySQL 的 taier 库已按对应版本初始化，Docker 容器能访问这两个服务。示例地址请替换为实际值：

~~~bash
export TAIER_DB_HOST=192.168.1.20
export TAIER_DB_PORT=3306
export TAIER_DB_USER=root
export TAIER_ZK_HOST=192.168.1.21
export TAIER_ZK_PORT=2181
read -r -s -p 'MySQL password: ' TAIER_DB_PASSWORD
echo
export TAIER_DB_PASSWORD

docker run -d \
  --name taier \
  --platform "$TAIER_PLATFORM" \
  --restart unless-stopped \
  -p 8090:8090 \
  -e ZK_HOST="$TAIER_ZK_HOST" \
  -e ZK_PORT="$TAIER_ZK_PORT" \
  -e DB_HOST="$TAIER_DB_HOST" \
  -e DB_PORT="$TAIER_DB_PORT" \
  -e DB_ROOT="$TAIER_DB_USER" \
  -e DB_PASSWORD="$TAIER_DB_PASSWORD" \
  -e HO_HEAP_SIZE=2048m \
  -e TZ=Asia/Shanghai \
  --mount type=volume,src=taier-logs,dst=/usr/taier/logs \
  --mount type=volume,src=taier-conf-path,dst=/usr/taier/confPath \
  "taier:local-$TAIER_ARCH"
~~~

该场景不使用 taier-net；若另外部署独立前端，应让前端和后端加入同一个自定义网络，或配置容器可达的后端地址。容器内 localhost 指向容器自身，不能直接代表宿主机上的数据库。

## 6. 使用 Compose 本地构建并启动

仓库已提供 docker-compose.local.yml，直接使用该文件，无需手工创建 YAML。原 docker-compose.yml 的官方镜像部署方式继续保留。

本节与第 4 节选择一种，避免端口冲突。Compose 会本地构建 Taier、MySQL 初始化镜像，拉取 ZooKeeper，并按依赖就绪状态启动服务。Java 和前端的编译仍需先完成第 2.1～2.3 节，up --build 不会自动执行 Maven 或 Yarn。

### 6.1 设置架构和密码

从仓库根目录、在同一个 Bash 终端执行。Apple Silicon 或 ARM64 Linux 设置 arm64，Intel/AMD x86_64 设置 amd64：

~~~bash
export TAIER_ARCH=arm64
# Intel/AMD 环境改为：export TAIER_ARCH=amd64

read -r -s -p 'MySQL password: ' TAIER_DB_PASSWORD
echo
export TAIER_DB_PASSWORD

docker compose -f docker-compose.local.yml config --quiet
~~~

平台直接由 TAIER_ARCH 推导为 linux/arm64 或 linux/amd64，不再需要单独设置 TAIER_PLATFORM。复用已有数据库卷时密码需保持一致。

Compose 将 docker/local/application.properties 只读挂载到容器，里面使用 DB_HOST、ZK_HOST 等占位符，因此不依赖你本地 conf/application.properties 的调试地址，也不需要 SPRING_APPLICATION_JSON。该配置用于本地 Compose 部署；单独发布或 docker run 仍需按第 2.4 节准备镜像内配置。

### 6.2 一条命令构建并启动

~~~bash
docker compose -f docker-compose.local.yml up -d --build

docker compose -f docker-compose.local.yml ps
docker compose -f docker-compose.local.yml logs -f taier
~~~

构建使用已有的 lib、插件目录和 taier-ui/dist。本地构建服务配置了 pull_policy: build，使用仓库 Dockerfile 构建本地镜像；ZooKeeper 使用官方 zookeeper:3.8。MySQL 初始化和 ZooKeeper 健康检查通过后，才启动 Taier。首次初始化可能需要几分钟，日志中不要出现 Application run failed 或 start error。

访问 http://localhost:8090/taier/，默认账号 admin@dtstack.com，密码 admin123。登录后修改默认密码，继续配置集群和租户。

### 6.3 同时启用独立前端

Taier 后端已包含页面，默认无需额外的前端容器。如果需要 Nginx 独立前端，启用 ui profile：

~~~bash
docker compose -f docker-compose.local.yml --profile ui up -d --build
docker compose -f docker-compose.local.yml --profile ui ps
~~~

访问 http://localhost:8080/taier/。该命令会同时管理 MySQL、ZooKeeper、Taier 和独立前端，不需要 taier-all 镜像。Nginx 转发到 taier:8090，后端首次就绪前可能短暂返回 502。

端口冲突时，可在启动前设置 TAIER_PORT、TAIER_UI_PORT，例如：

~~~bash
export TAIER_PORT=18090
export TAIER_UI_PORT=18080
docker compose -f docker-compose.local.yml --profile ui up -d --build
~~~

### 6.4 日志、停止与更新

~~~bash
docker compose -f docker-compose.local.yml logs --tail 100 taier-db taier-zk taier
docker compose -f docker-compose.local.yml stop
docker compose -f docker-compose.local.yml down
~~~

如果启用了独立前端，stop/down 时同样加 --profile ui，使前端一起纳入管理。命名卷持久化 MySQL、ZooKeeper、Taier 日志和上传配置；down 默认保留这些卷，不要用 down -v 处理普通启动故障。

修改 Java 或前端后先重新编译对应产物，再执行 up -d --build；仅更新启动脚本或 Dockerfile 时直接重新构建即可。修改 docker/local/application.properties 后，重启 Taier 以重新加载配置。基础镜像拉取网络问题仍按第 8 节处理。

## 7. 更新与验证

~~~bash
docker image inspect "taier:local-$TAIER_ARCH" \
  --format '{{.Os}}/{{.Architecture}}'
docker logs --tail 200 taier
curl -I http://127.0.0.1:8090/taier/
~~~

Compose 场景使用 docker compose -f docker-compose.local.yml logs -f taier。日志出现 Application run failed 或 start error 表示启动失败；旧 main 的 taier start end 日志不是成功标志。

更新 Java 代码时重新打包并构建镜像；更新前端时先重新编译前端、复制资源、打包后端，再构建镜像；只更新 conf/bin 时重建镜像即可。已有容器不会因同名镜像重建而自动更新。

docker run 场景先停止旧容器，再改名保留，之后重新执行对应启动命令：

~~~bash
docker stop taier
docker rename taier "taier-backup-$(date +%Y%m%d%H%M%S)"
~~~

Compose 场景可直接构建并更新 Taier：

~~~bash
docker compose -f docker-compose.local.yml up -d --build taier
~~~

不要删除已有数据库卷来实现应用更新。重新创建后验证登录、组件连通性和任务执行；Taier 镜像不自动提供完整 Flink/Spark/ChunJun 环境，需按组件要求准备和挂载插件，参考 [Flink on YARN](../../functions/component/flink-on-yarn.md)。

## 8. 常见问题

| 现象 | 检查和处理 |
| --- | --- |
| esbuild 下载 ECONNRESET / TLS 断开 | 检查本机 npm/Yarn 源；按第 2.1 节同时设置 registry。保留 yarn.lock，跨平台 node_modules 移到备份后重装。旧版 esbuild 的 npm 安装失败后会回退到硬编码 npmjs 地址，应先处理最前面的 npm 错误。 |
| load metadata 阶段 failed size validation | 尚未复制应用产物。检查 Docker Desktop 的镜像源、代理、DNS；去掉占位/失效源。不要首先清理全部镜像或卷。 |
| no matching manifest / exec format error | 检查基础镜像是否支持目标平台、--platform 是否正确，以及本地二进制架构。标签名本身不决定架构。 |
| Unable to create tempDir / ../logs/node.gc 不存在 | 检查镜像是否包含更新后的 base.sh；该脚本创建绝对路径临时目录和日志目录。重新构建并重建容器，挂载目录应可写。 |
| org/jacoco/.../Offline 缺失 | 用第 2.2 节 clean package -Djacoco.skip=true 重新生成部署包。 |
| 传 DB_HOST 后仍连旧数据库 | 检查第 2.4 节占位配置是否已复制进新镜像，以及容器是否已重建。 |
| 页面 404 或旧页面 | 检查前端构建、static 复制、后端打包顺序；确认运行的是新镜像，且没有挂载空目录遮蔽 JAR。 |
| 容器启动后退出或重启 | 查看完整日志；检查 DB/ZK、初始化表、账号和 Docker 可用内存。不要只依据容器启动命令返回的 ID 判断成功。 |

检查基础镜像源和拉取网络时，可执行：

~~~bash
docker info --format '{{json .RegistryConfig.Mirrors}}'
docker pull --platform "$TAIER_PLATFORM" eclipse-temurin:8-jre-jammy
docker pull --platform "$TAIER_PLATFORM" mysql:8.0
docker pull --platform "$TAIER_PLATFORM" nginx:stable-alpine
~~~

直连 Docker Hub 超时时需配置 Docker 可用代理或经过验证的镜像源。Docker Desktop 配置入口参见[官方设置说明](https://docs.docker.com/desktop/settings-and-maintenance/settings/)。本文使用 MySQL 8.0 的认证参数，不应直接替换成 MySQL 8.4 或 latest 后继续照搬。
