# Neo-B 2.4.0 最终验证报告

> 阶段记录：本页保留首次实服结果。后续已为 1.21.5、1.21.6 验证绝对世界路径启动方式并通过完整 smoke；其余版本也已完成验证。当前结论见 [整体扩展验证](version-expansion-validation.md)，本页失败记录不删除或改写。

## 结论

本轮在 2026-09-05 UTC 执行，因确定性启动故障按任务要求提前返回：**2 个完整通过、2 个构建通过但实服启动失败、9 个未执行**。不能据此宣称 Neo-B 全部 13 个目标通过。

- `neoforge-1.21.3`、`neoforge-1.21.4`：当前源码 build、verifyArchive、完整 installed-server smoke 通过。
- `neoforge-1.21.5`、`neoforge-1.21.6`：build、verifyArchive 通过；NightConfig 3.8.2 对临时世界配置执行 `REPLACE_ATOMIC` 时拼出重复相对路径，服务端在 Done 前退出。
- 其余目标未继续执行，不引用历史构建或历史 26.2 Java 25 smoke 作为本轮通过证据。
- 未修改生产源码、构建脚本、真实 world/config；仅新增本报告，构建及 smoke 写入各自 build 临时目录。未提交、未 push，未覆盖旧中间报告。

## 命令与环境

从 `/root/dev/mc` 执行。每一条 build/smoke 都带有如下完整环境：

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs -Ptarget=<target> -PcoreTestJavaVersion=<matrix.java> build --max-workers=2
```

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs --target <target> --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
```

日志分别重定向至 `build/verification-2.4.0/<target>.build.log` 与 `<target>.smoke.log`（均相对于仓库）。mkdir 单独执行；目标并发只通过 `multi_tool_use.parallel`，每批两个目标，外层工具 timeout 均为 650 秒。先完成本批 build 并核实 `:platform:verifyArchive`，再启动本批 smoke。

本轮已执行的四个目标初始都没有安装 marker，因此没有添加 `--skip-install`，安装器正常完成并创建真实 marker。预检时 1.21.8、1.21.11、26.2 有匹配当前 loader URL 的 marker，但本轮尚未运行这些目标。未发生网络失败，不做人工重试；脚本自带下载重试参数未修改。确定性运行故障不重试、不伪造缓存或安装状态。

构建入口固定使用 Java 21；全部目标使用 ModDev。1.21 系列 matrix 为 Gradle 8 / Java 21；26 系列为 Gradle 9 / Java 25 工具链及实服运行，不能混称为 Gradle 自身用 Java 25。已执行构建的 Gradle 日志为 8.13，`coreTestJavaVersion=21`。

## 逐目标结果

actualJDK 指本轮 `java.log` / `result.json.java` 实测实服 Java。完整通过包含 Done、Minecraft/JVM 指标、tick 推进、公共 tags、强制 GC 计数增加、entities 重载 off/on、stop 退出 0、portsClosed。H1-H4 的完整哈希及证据见下节。

| 目标 | NeoForge Loader / channel | matrix Gradle / Java | actualJDK | build / verifyArchive | GC before→after | 本轮 smoke / hash 证据与限制 |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.21.3 | 21.3.97 / stable | 8 / 21 | OpenJDK 21.0.12.1+1 | 通过 / 通过，28s | 0→1 | 完整通过；H1 四方一致 |
| neoforge-1.21.4 | 21.4.157 / stable | 8 / 21 | OpenJDK 21.0.12.1+1 | 通过 / 通过，34s | 0→1 | 完整通过；H2 四方一致 |
| neoforge-1.21.5 | 21.5.98 / stable | 8 / 21 | OpenJDK 21.0.12.1+1 | 通过 / 通过，41s | 未到达 | Done 前失败；H3 四方一致，不证明运行功能通过 |
| neoforge-1.21.6 | 21.6.20-beta / **beta** | 8 / 21 | OpenJDK 21.0.12.1+1 | 通过 / 通过，40s | 未到达 | Done 前失败；H4 四方一致，不证明运行功能通过 |
| neoforge-1.21.7 | 21.7.25-beta / **beta** | 8 / 21 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-1.21.8 | 21.8.54 / stable | 8 / 21 | 未实测 | 未执行 | 未实测 | 已有安装 marker 不构成本轮运行证据 |
| neoforge-1.21.9 | 21.9.16-beta / **beta** | 8 / 21 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-1.21.10 | 21.10.64 / stable | 8 / 21 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-1.21.11 | 21.11.45 / stable | 8 / 21 | 未实测 | 未执行 | 未实测 | 已有安装 marker 不构成本轮运行证据 |
| neoforge-26.1 | 26.1.0.19-beta / **beta** | 9 / 25 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-26.1.1 | 26.1.1.15-beta / **beta** | 9 / 25 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-26.1.2 | 26.1.2.103 / stable | 9 / 25 | 未实测 | 未执行 | 未实测 | 因前述阻塞提前返回；无本轮 hash 绑定 |
| neoforge-26.2 | 26.2.0.76 / stable | 9 / 25 | 未实测 | 未执行 | 未实测 | 已有 marker 与历史 Java 25 smoke 不构成本轮证据 |

## 哈希与证据

已重新读取并计算四个目标的以下三份 JAR SHA-256，同时与 `result.json.jarSha256` 和本轮 `.smoke.log` 中 hash 对比，全部一致；元数据版本均为 **2.4.0**。

- current JAR：`build/<target>/libs/forgeexporter-2.4.0-<target>.jar`。
- evidence JAR：对应证据目录中的同名 JAR。
- installed JAR：`build/smoke/<target>/server/mods/forgeexporter-2.4.0-<target>.jar`。
- result：对应证据目录内 `result.json`，不是其他历史 run 的结果。

| 编号 | 目标 | 三份文件及 result 一致的 SHA-256 | 本轮证据目录（相对仓库） |
| --- | --- | --- | --- |
| H1 | neoforge-1.21.3 | `ec57318c9518d050ea3e322a47a9d1f1400a3724cda2f84dd81babfdd269bdde` | `build/smoke/neoforge-1.21.3/runs/2026-09-05T14-13-44.086Z/` |
| H2 | neoforge-1.21.4 | `c5582f5c96c351572749b14ebb2598e80ef24277f10a99ce584335b5ffef8688` | `build/smoke/neoforge-1.21.4/runs/2026-09-05T14-13-44.086Z/` |
| H3 | neoforge-1.21.5 | `6725a51fb057d701a9ba3e32746620584b9980bb182936614a75906d4340f855` | `build/smoke/neoforge-1.21.5/runs/2026-09-05T14-17-14.207Z/` |
| H4 | neoforge-1.21.6 | `7fc44ab66c34d8add98e705266988a147d480931a7ab9e00f4dbfbf330c2c05a` | `build/smoke/neoforge-1.21.6/runs/2026-09-05T14-17-14.211Z/` |

每个已执行目标的构建日志均包含 `Verified installable archive`，而非仅看到任务名。H1/H2 保存 `metrics.prom`、`metrics-gc.prom`、`metrics-off.prom`、`metrics-on.prom`、`gc-command.log`、`server.log`、`java.log`、`archive.log`、`metadata.log` 和 `result.json`。H3/H4 未到指标阶段，因此不存在本轮 GC/reload 成功证据。

## 启动阻塞

两个服务端都已经识别 `Forge Exporter 2.4.0` 与正确 NeoForge 版本，随后在加载 `./smoke-world/serverconfig/neoforge-server.toml` 时报告配置需要修正，写回失败：

```text
com.electronwill.nightconfig.core.io.WritingException:
Failed to write (REPLACE_ATOMIC) the config to: ./smoke-world/serverconfig/neoforge-server.toml
Caused by: java.nio.file.NoSuchFileException:
./smoke-world/serverconfig/./smoke-world/serverconfig/neoforge-server.new.tmp.toml
```

- [1.21.5 server.log](../build/smoke/neoforge-1.21.5/runs/2026-09-05T14-17-14.207Z/server.log)：第 40 行 WritingException，第 55 行重复相对路径；调用经过 NightConfig 3.8.2、FML 7.0.13 `ConfigTracker.writeConfig`。
- [1.21.6 server.log](../build/smoke/neoforge-1.21.6/runs/2026-09-05T14-17-14.211Z/server.log)：第 40 行 WritingException，第 55 行重复相对路径；调用经过 NightConfig 3.8.2、FML 9.0.2 `ConfigTracker.writeConfig`。
- 随后的 `Exception stopping the server` 为世界尚未完成初始化时的 NPE，不能计为正常 stop 0。
- 两份本轮 smoke 命令均退出 1，result 为 `failed`，错误是 `Server exited while waiting for server Done`；没有超时、没有中断。脚本在该早期失败路径不记录服务端 exit 字段，因此不推断服务端具体退出码。

这是本次实际命令得到的运行阻塞，日志明确指向 loader/NightConfig 配置写回路径，不是网络错误或 exporter ClassNotFoundException。未做最小化实验、依赖替换、临时目录补齐或源码修复，不把日志定位夸大为已验证的修复方案。

## 清理与限制

四个目标的本轮 server.log 均未检出 exporter `ClassNotFoundException`、`Missing metadata`、`Missing data pack` 或缺失 `pack.mcmeta`；对失败目标，该结论仅覆盖 Done 前已执行路径，不能证明尚未触达的异步 GC 路径正常。

H1/H2 的 `result.json` 明确包含 `done=true`、`jvmMetrics=true`、`commonTags=true`、`ticking=true`、`gcPause=true`、`reloadOff=true`、`reloadOn=true`、`gracefulStop=true`、`portsClosed=true`、`noExporterClassloaderErrors=true`，exit 为 `{code:0,signal:null}`。H3/H4 仅有 `installed=true`，其余验收项未完成。

结束前独立 TCP 探测均得到连接拒绝，并以 `ss -ltnp` 复核以下八个端口无监听：

| 目标 | game / metrics | smoke 锁 | 结束状态 |
| --- | --- | --- | --- |
| neoforge-1.21.3 | 34437 / 39013 | 不存在 | 正常 stop 0，双端口关闭 |
| neoforge-1.21.4 | 36981 / 41055 | 不存在 | 正常 stop 0，双端口关闭 |
| neoforge-1.21.5 | 32917 / 35505 | 不存在 | 启动失败后退出，独立确认双端口关闭 |
| neoforge-1.21.6 | 46715 / 37265 | 不存在 | 启动失败后退出，独立确认双端口关闭 |

进程检查未发现本组 build/smoke/安装器/服务端 Java 残留；single-use Gradle daemon 已退出。没有停止其他验证组的进程，没有抢删其他目标的锁。

运行期间只使用 `build/smoke/<target>/server` 临时服务端与临时世界，EULA 仅由原脚本复制用户已有 `run/eula.txt`。默认临时配置为回环端口、低视距、`sync-chunk-writes=false`，本轮不覆盖生产世界持久化、多模组兼容、真实玩家负载、长时间稳定性或同步磁盘停机耗时。

保留 H1/H2 的 SLF4J 无 provider / NOP 告警；终端能力、union assets URL、配置默认项修正等外部告警不单独判失败。1.21.11 与 26 系列本轮未运行，因此不声称本轮检出了 Netty kqueue 等历史外部告警，也不将历史告警或历史成功冒充本轮证据。
