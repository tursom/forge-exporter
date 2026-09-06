#!/usr/bin/env node
/**
 * 已安装服务端的端到端冒烟验证，而不是开发环境启动或仅检查 JAR 文件名。
 * 读取与 Gradle 相同的目标矩阵，依次验证安装、指标、标签、GC、重载和停机。
 * build/smoke 是本脚本专用的临时空间，其中的 mods 和配置会被覆盖；不得放生产数据。
 * 只复制用户已接受的 EULA，不代替用户接受条款。进程组清理按 Linux 环境设计。
 */
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import fs from 'node:fs/promises';
import http from 'node:http';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { serverArguments } from './smoke-launch.mjs';
import { probeMinecraftStatus } from './minecraft-status.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const hash = buffer => createHash('sha256').update(buffer).digest('hex');
const children = new Set();
let interrupted = false;
// 子进程以独立进程组启动；超时或中断时清理整组，包括安装器派生的辅助 Java 进程。
// 这里只终止本脚本记录的子进程，不扫描或停止机器上的其他 Minecraft 服务。
function kill(child) {
  if (child.exitCode === null && child.signalCode === null) {
    try { process.kill(-child.pid, 'SIGKILL'); } catch (error) { if (error.code !== 'ESRCH') throw error; }
  }
}
/** 通过回环地址上的临时监听获取空闲端口；关闭到实际绑定之间仍可能存在端口争用。 */
async function freePort(excluded = []) {
  const server = net.createServer();
  await new Promise((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', resolve); });
  const port = server.address().port;
  await new Promise(resolve => server.close(resolve));
  return excluded.includes(port) ? freePort(excluded) : port;
}
/** TCP 拒绝连接才算端口未开放；超时或其他网络错误不能冒充成功证据。 */
export async function isOpen(port) {
  return new Promise((resolve, reject) => {
    const socket = new net.Socket();
    let outcome;
    const timer = setTimeout(() => finish(new Error(`TCP probe timed out on port ${port}`)), 1000);
    const finish = (error, value) => {
      if (outcome) return;
      outcome = { error, value };
      clearTimeout(timer);
      socket.destroy();
    };
    socket.once('close', () => {
      socket.removeAllListeners();
      if (!outcome) reject(new Error(`TCP probe closed unexpectedly on port ${port}`));
      else if (outcome.error) reject(outcome.error);
      else resolve(outcome.value);
    });
    socket.once('connect', () => finish(null, true));
    socket.on('error', error => error.code === 'ECONNREFUSED' ? finish(null, false) : finish(error));
    socket.connect({ host: '127.0.0.1', port });
  });
}

/** 等待服务端主动关闭首包不完整或空连接；本地兜底销毁不能算通过。 */
export async function assertIdleConnectionClosed(port, prefix = '') {
  const started = performance.now();
  return new Promise((resolve, reject) => {
    const socket = new net.Socket();
    let connected = false;
    let failure;
    let reset = false;
    // 兼容传输层 2s 或 5s 的首包期限，不以过短的客户端期限制造误报。
    const timer = setTimeout(() => {
      failure = new Error(`Server did not close ${JSON.stringify(prefix)} connection within 8000ms`);
      socket.destroy();
    }, 8000);
    socket.once('connect', () => {
      connected = true;
      if (prefix) socket.write(prefix);
    });
    socket.on('data', () => {
      failure = new Error('Unexpected response to incomplete initial packet');
      socket.destroy();
    });
    socket.on('error', error => {
      if (connected && error.code === 'ECONNRESET') reset = true;
      else failure = error;
    });
    socket.once('close', () => {
      clearTimeout(timer);
      socket.removeAllListeners();
      if (failure) reject(failure);
      else if (!connected) reject(new Error('Idle TCP probe never connected'));
      else resolve({ prefix, closedByServer: true, reset, elapsedMs: performance.now() - started, deadlineMs: 8000 });
    });
    socket.connect({ host: '127.0.0.1', port });
  });
}

/** 用标准 HTTP 客户端解析响应，只把本次 GET 请求的前四字节延迟分开发送。 */
export async function fragmentedMetricsRequest(port) {
  const agent = new http.Agent({ keepAlive: false });
  let socket;
  let fragmentTimer;
  let cancelWrite;
  let prefixWrites = 0;
  agent.createConnection = settings => {
    socket = net.createConnection(settings);
    socket.setNoDelay(true);
    const write = socket.write.bind(socket);
    let firstWrite = true;
    let queue = Promise.resolve();
    // ClientRequest 的后续写入也串行排队，不能越过尚未发完的 GET 前缀。
    socket.write = (chunk, encoding, callback) => {
      if (typeof encoding === 'function') { callback = encoding; encoding = undefined; }
      const bytes = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk, encoding);
      const fragment = firstWrite;
      firstWrite = false;
      queue = queue.then(() => new Promise((resolve, reject) => {
        const done = error => { cancelWrite = undefined; error ? reject(error) : resolve(); };
        cancelWrite = () => done(new Error('Fragmented HTTP request cancelled'));
        if (socket.destroyed) { cancelWrite(); return; }
        if (!fragment) { write(bytes, done); return; }
        if (bytes.subarray(0, 4).toString() !== 'GET ') { done(new Error('Expected GET prefix')); return; }
        let offset = 0;
        const next = () => {
          if (socket.destroyed) { done(new Error('Fragmented HTTP socket closed')); return; }
          if (offset === 4) { write(bytes.subarray(offset), done); return; }
          write(bytes.subarray(offset, ++offset), error => {
            if (error) { done(error); return; }
            prefixWrites++;
            fragmentTimer = setTimeout(next, 25);
          });
        };
        next();
      }));
      queue.then(() => callback?.(), error => { callback?.(error); socket.destroy(error); });
      // 请求体为空且整个请求很小，不会依赖 drain 来继续产生数据。
      return true;
    };
    return socket;
  };
  try {
    const response = await new Promise((resolve, reject) => {
      const request = http.get({ hostname: '127.0.0.1', port, path: '/metrics', agent,
        headers: { Connection: 'close' }, signal: AbortSignal.timeout(5000) }, incoming => {
        const chunks = [];
        let length = 0;
        incoming.on('data', chunk => {
          length += chunk.length;
          if (length > 8 * 1024 * 1024) request.destroy(new Error('Metrics response exceeds 8MiB'));
          else chunks.push(chunk);
        });
        incoming.on('error', reject);
        incoming.once('end', () => resolve({ statusCode: incoming.statusCode, body: Buffer.concat(chunks).toString('utf8') }));
      });
      request.on('error', reject);
    });
    return { ...response, prefixWrites };
  } finally {
    clearTimeout(fragmentTimer);
    cancelWrite?.();
    const closed = socket && !socket.closed ? new Promise(resolve => socket.once('close', resolve)) : Promise.resolve();
    agent.destroy();
    socket?.destroy();
    await closed;
  }
}
/** 从安装器产出的 libraries 目录查找启动参数文件，不硬编码不同世代的启动主类。 */
async function findFiles(dir, name) {
  const found = [];
  for (const entry of await fs.readdir(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) found.push(...await findFiles(full, name));
    else if (entry.name === name) found.push(full);
  }
  return found;
}
/**
 * 验证一个矩阵目标。server 目录可复用已安装的库和测试世界，runs 目录每次单独留证。
 * 每个结果绑定精确 JAR 哈希；即便模组版本号相同，也不能把旧构建的结果当作新构建证明。
 * 同一目标用排他锁防止并发覆盖测试配置，finally 负责回收进程、写结果并释放锁。
 */
async function smoke(target, options, matrix, eula) {
  const spec = matrix[target];
  const base = path.join(root, 'build/smoke', target);
  const serverDir = path.join(base, 'server');
  const recordDir = path.join(base, 'runs', new Date().toISOString().replaceAll(':', '-'));
  await fs.mkdir(recordDir, { recursive: true });
  // 排他创建失败即说明该目标已被占用；不得抢删另一个测试进程持有的锁。
  const lock = await fs.open(path.join(base, 'lock'), 'wx');
  const reuseMinecraftPort = options['reuse-minecraft-port'] === true;
  const result = { target, spec, startedAt: new Date().toISOString(), status: 'failed', recordDir,
    reuseMinecraftPort, gameplayCoverage: 'server-list-status-and-ping-only; no authenticated login', checks: {} };
  const deadline = Date.now() + Number(options.timeout) * 1000;
  const owned = new Set();
  let timedOut = false;
  const watchdog = setTimeout(() => { timedOut = true; for (const child of owned) kill(child); }, Number(options.timeout) * 1000);
  /**
   * 启动受本目标时间预算约束的子进程，完整输出写入证据日志。
   * 内存仅保留末尾输出供就绪检测使用；写日志串行排队，close 后等待写完再报告退出。
   */
  function run(command, argv, logName) {
    if (interrupted || timedOut || Date.now() >= deadline) throw new Error('Smoke run cancelled or deadline exceeded');
    const child = spawn(command, argv, { cwd: serverDir, detached: true, stdio: ['pipe', 'pipe', 'pipe'] });
    child.stdin.on('error', () => {});
    children.add(child); owned.add(child);
    let output = '';
    const log = fs.open(path.join(recordDir, logName), 'a');
    let writes = Promise.resolve();
    const collect = chunk => {
      output = (output + chunk.toString()).slice(-256000);
      writes = writes.then(async () => (await log).write(chunk));
    };
    child.stdout.on('data', collect); child.stderr.on('data', collect);
    const done = new Promise(resolve => {
      let spawnError;
      child.once('error', error => { spawnError = error.message; });
      child.once('close', async (code, signal) => {
        await writes; await (await log).close(); children.delete(child); owned.delete(child);
        resolve({ code, signal, error: spawnError });
      });
    });
    child.finished = done;
    return { child, done, output: () => output };
  }
  /** 运行必须成功退出的短命令，例如安装器、归档检查与 jcmd；非零退出立即失败。 */
  async function command(cmd, argv, log) {
    const proc = run(cmd, argv, log);
    const exit = await proc.done;
    if (exit.code !== 0) throw new Error(`${cmd} failed: ${JSON.stringify(exit)}; see ${log}`);
    return proc.output();
  }
  /** 条件等待同时受局部超时、目标总截止时间、进程退出和用户中断约束。 */
  async function until(test, description, milliseconds, proc) {
    const end = Math.min(deadline, Date.now() + milliseconds);
    while (Date.now() < end && !timedOut && !interrupted) {
      if (proc && (proc.child.exitCode !== null || proc.child.signalCode !== null)) throw new Error(`Server exited while waiting for ${description}`);
      if (await test()) return;
      await delay(500);
    }
    throw new Error(`Timeout waiting for ${description}`);
  }
  try {
    await fs.mkdir(serverDir, { recursive: true });
    const javaHome = process.env[`JAVA_HOME_${spec.java}_X64`] || process.env[`JAVA${spec.java}_HOME`]
      || `/usr/lib/jvm/java-${spec.java}-openjdk`;
    const java = path.join(javaHome, 'bin/java');
    result.java = (await command(java, ['-version'], 'java.log')).trim();
    const coordinate = spec.loader === 'forge' ? `${spec.minecraftVersion}-${spec.loaderVersion}` : spec.loaderVersion;
    const installerName = `${spec.loader === 'forge' ? 'forge' : 'neoforge'}-${coordinate}-installer.jar`;
    const installerUrl = spec.loader === 'forge'
      ? `https://maven.minecraftforge.net/net/minecraftforge/forge/${coordinate}/${installerName}`
      : `https://maven.neoforged.net/releases/net/neoforged/neoforge/${coordinate}/${installerName}`;
    result.installerUrl = installerUrl;
    // 安装完成标记绑定官方安装器 URL；加载器版本改变后不能盲目复用旧安装目录。
    const marker = path.join(serverDir, '.smoke-installed.json');
    let installed;
    try { installed = JSON.parse(await fs.readFile(marker, 'utf8')); } catch {}
    if (installed?.url !== installerUrl) {
      if (options['skip-install']) throw new Error('No matching completed installation');
      await command('curl', ['--fail', '--location', '--retry', '2', '--retry-all-errors', '--connect-timeout', '30', '--max-time', '180', '--output', installerName, installerUrl], 'download.log');
      result.installerSha256 = hash(await fs.readFile(path.join(serverDir, installerName)));
      await command(java, ['-Xmx2G', '-jar', installerName, '--installServer'], 'installer.log');
      await fs.writeFile(marker, JSON.stringify({ url: installerUrl, sha256: result.installerSha256 }));
    } else result.installerSha256 = installed.sha256;
    result.checks.installed = true;
    if (options['install-only']) { result.status = 'installed-only'; return result; }
    // 默认精确匹配当前 mod_version 与目标名称，不使用通配符挑选可能过期的 JAR。
    const properties = await fs.readFile(path.join(root, 'gradle.properties'), 'utf8');
    const version = properties.match(/^mod_version\s*=\s*(.+)$/m)?.[1].trim();
    if (!version) throw new Error('Missing mod_version');
    const jar = options.jar ? path.resolve(options.jar) : path.join(root, 'build', target, 'libs', `forgeexporter-${version}-${target}.jar`);
    if (/dev-thin|sources|javadoc/.test(path.basename(jar))) throw new Error('Refusing a development/non-production artifact');
    const archive = await fs.readFile(jar);
    result.jar = jar; result.jarSha256 = hash(archive);
    // 先把待测字节固定为证据副本，再检查内置运行库和实际加载器元数据。
    // 测试期间重新构建项目不会改变本次已复制的安装文件和哈希。
    const stagedJar = path.join(recordDir, path.basename(jar));
    await fs.writeFile(stagedJar, archive);
    await command(path.join(javaHome, 'bin/jar'), ['tf', stagedJar], 'archive.log');
    const entries = await fs.readFile(path.join(recordDir, 'archive.log'), 'utf8');
    for (const required of ['live/noumifuurinn/ForgeExporter.class', 'live/noumifuurinn/exporter/ExporterRuntime.class', 'live/noumifuurinn/lib/io/micrometer/prometheusmetrics/PrometheusMeterRegistry.class']) {
      if (!entries.split('\n').includes(required)) throw new Error(`Not a shaded production artifact: missing ${required}`);
    }
    const metadataPath = spec.template === 'neoforge' ? 'META-INF/neoforge.mods.toml' : 'META-INF/mods.toml';
    const metadata = await command('unzip', ['-p', stagedJar, metadataPath], 'metadata.log');
    result.jarVersion = metadata.match(/^\s*version\s*=\s*"([^"]+)"/m)?.[1];
    if (!result.jarVersion || !metadata.includes(spec.minecraftVersion)) throw new Error('Artifact metadata does not match selected target');
    if (!options.jar && result.jarVersion !== version) throw new Error('Artifact metadata version differs from current mod_version');
    // 以下覆盖操作仅针对专用临时服务器；保留世界只是为了加快重复验证。
    // 使用回环地址和独立端口，且关闭同步区块写入，因此不验证生产持久化与同步停机耗时。
    await fs.rm(path.join(serverDir, 'mods'), { recursive: true, force: true });
    await fs.mkdir(path.join(serverDir, 'mods'));
    await fs.writeFile(path.join(serverDir, 'mods', path.basename(jar)), archive);
    await fs.writeFile(path.join(serverDir, 'eula.txt'), eula);
    const gamePort = await freePort(); const configuredMetricsPort = await freePort([gamePort]);
    const metricsPort = reuseMinecraftPort ? gamePort : configuredMetricsPort;
    // ports 只记录实际访问端口；复用时不能把未监听的配置端口冒充独立端点。
    result.ports = { game: gamePort, metrics: metricsPort };
    result.configuredMetricsPort = configuredMetricsPort;
    result.metricsUrl = `http://127.0.0.1:${metricsPort}/metrics`;
    await fs.writeFile(path.join(serverDir, 'server.properties'), `server-ip=127.0.0.1\nserver-port=${gamePort}\nonline-mode=true\nenable-query=false\nenable-rcon=false\nlevel-name=smoke-world\nlevel-seed=1\nview-distance=2\nsimulation-distance=2\nmax-players=1\nspawn-protection=0\ngenerate-structures=false\nsync-chunk-writes=false\nmotd=Isolated runtime smoke\n`);
    await fs.mkdir(path.join(serverDir, 'config'), { recursive: true });
    const loaderConfigName = spec.loader === 'forge' ? 'forge-server.toml' : 'neoforge-server.toml';
    for (const directory of ['config', 'smoke-world/serverconfig']) {
      await fs.mkdir(path.join(serverDir, directory), { recursive: true });
      await fs.writeFile(path.join(serverDir, directory, loaderConfigName), '[server]\nadvertiseDedicatedServerToLan = false\n');
    }
    // 非空公共标签用于验证配置解析与跨指标传播，不能只测试默认空标签。
    const configFile = path.join(serverDir, 'config/forgeexporter-common.toml');
    const meters = ['processor', 'gc', 'entities', 'loadedChunks', 'memory', 'playerOnline', 'playersWorld', 'threads', 'tickDurationAverage', 'tickDurationMax', 'tickDurationMedian', 'tickDurationMin', 'tps', 'worldSize'];
    const config = `prefix = "mc."\ntags = { server = "smoke-${target}" }\n[prometheus]\nenabled = true\nhost = "127.0.0.1"\nport = ${configuredMetricsPort}\nreuseMinecraftPort = ${reuseMinecraftPort}\nunixSocketPath = ""\n[meters]\n${meters.map(key => `${key} = true`).join('\n')}\n`;
    await fs.writeFile(configFile, config);
    // 1.16.5 直接启动 Forge JAR；现代安装器通过参数文件配置模块路径、主类和库。
    let launch;
    if (spec.legacyLifecycle) launch = ['-jar', `forge-${coordinate}.jar`];
    else {
      const matches = await findFiles(path.join(serverDir, 'libraries'), 'unix_args.txt');
      const expected = matches.filter(file => file.includes(`/${coordinate}/`));
      if (expected.length !== 1) throw new Error(`Expected one installed unix_args.txt, found ${JSON.stringify(expected)}`);
      launch = [`@${path.relative(serverDir, expected[0])}`];
    }
    result.launch = [java, ...serverArguments(target, serverDir, launch)];
    const proc = run(java, result.launch.slice(1), 'server.log');
    await until(() => /Done \([\d.,]+s\)!/.test(proc.output()), 'server Done', 300000, proc);
    result.checks.done = true;
    result.checks.minecraftStatus = {};
    if (reuseMinecraftPort) result.checks.configuredMetricsPortClosed = {};
    const statusProbe = async phase => {
      result.checks.minecraftStatus[phase] = await probeMinecraftStatus({ port: gamePort });
      if (reuseMinecraftPort) {
        if (await isOpen(configuredMetricsPort)) throw new Error(`Configured independent metrics port ${configuredMetricsPort} is unexpectedly open`);
        result.checks.configuredMetricsPortClosed[phase] = true;
      }
    };
    // 独立模式也做游戏协议回归；只验证服务列表，不声称完成玩家认证登录。
    // 新版 Done 早于 ServerStarted 回调返回和初始 status 构造；等待可用响应，
    // 不能将这一短暂空状态当作协议损坏。固定总预算，不放宽每次探测的帧/Pong 校验。
    let initialStatusError;
    try {
      await until(async () => {
        try { await statusProbe('beforeScrape'); return true; }
        catch (error) { initialStatusError = error; return false; }
      }, 'initial Minecraft Status/Pong readiness', 30000, proc);
    } catch (error) {
      throw new Error(`${error.message}; last status error: ${initialStatusError?.message}`);
    }
    if (reuseMinecraftPort) {
      result.checks.minecraftStatus.fragmentedHandshake = await probeMinecraftStatus({ port: gamePort, fragmented: true });
    }
    // 日志出现 Done 只证明游戏启动，还要确认端点暴露游戏/JVM 指标且 Tick 实际前进。
    // 重载期间端口会短暂关闭，单次请求失败先视为未就绪，再由整体超时判定失败。
    const scrape = async (port = metricsPort) => {
      try {
        const response = await fetch(`http://127.0.0.1:${port}/metrics`, { signal: AbortSignal.timeout(3000) });
        return response.ok ? await response.text() : '';
      } catch { return ''; }
    };
    const required = ['mc_tps', 'mc_entities', 'mc_loaded_chunks', 'mc_players_world', 'mc_tick_duration_average', 'mc_tick_duration_min', 'mc_tick_duration_max', 'mc_tick_duration_median'];
    const samples = text => text.split('\n').filter(line => line && !line.startsWith('#'));
    const has = (text, name) => samples(text).some(line => line.startsWith(`${name}{`) || line.startsWith(`${name} `));
    let metrics;
    await until(async () => {
      metrics = await scrape();
      return required.every(name => has(metrics, name)) && /^(?:mc_)?jvm_memory_used_bytes[{ ]/m.test(metrics) && /^(?:mc_)?jvm_threads_live_threads[{ ]/m.test(metrics)
        && samples(metrics).some(line => /^mc_tick_duration_average[{ ]/.test(line) && Number(line.split(/\s+/).at(-1)) > 0);
    }, 'Minecraft, tick-duration and JVM metric samples', 45000, proc);
    await fs.writeFile(path.join(recordDir, 'metrics.prom'), metrics);
    result.checks.metrics = required;
    result.checks.jvmMetrics = true;
    if (!samples(metrics).every(line => line.includes(`server="smoke-${target}"`))) throw new Error('Common tags were not preserved');
    result.checks.commonTags = true;
    const ticks = samples(metrics).filter(line => /^mc_(tps|tick_duration_)/.test(line));
    if (ticks.some(line => !Number.isFinite(Number(line.split(/\s+/).at(-1))))) throw new Error('Nonfinite tick metric');
    if (!ticks.some(line => line.startsWith('mc_tick_duration_average') && Number(line.split(/\s+/).at(-1)) > 0)) throw new Error('Tick duration never advanced');
    result.checks.ticking = true;
    if (reuseMinecraftPort) {
      const fragmented = await fragmentedMetricsRequest(gamePort);
      if (fragmented.statusCode !== 200 || fragmented.prefixWrites !== 4
          || !required.every(name => has(fragmented.body, name))
          || !samples(fragmented.body).every(line => line.includes(`server="smoke-${target}"`))) {
        throw new Error('Fragmented GET /metrics did not return expected metrics and tags');
      }
      await fs.writeFile(path.join(recordDir, 'metrics-fragmented.prom'), fragmented.body);
      result.checks.fragmentedHttp = { statusCode: fragmented.statusCode, prefixWrites: fragmented.prefixWrites,
        responseBytes: Buffer.byteLength(fragmented.body), metricsVerified: true };
      result.checks.httpRouting = {};
      for (const [name, method, route, expected] of [
        ['unknownPath', 'GET', '/smoke-unknown-path', 404], ['methodNotAllowed', 'POST', '/metrics', 405],
      ]) {
        const response = await fetch(`http://127.0.0.1:${gamePort}${route}`, {
          method, headers: { Connection: 'close' }, signal: AbortSignal.timeout(5000),
        });
        await response.arrayBuffer();
        result.checks.httpRouting[name] = { method, path: route, statusCode: response.status, expected };
        if (response.status !== expected) throw new Error(`${method} ${route}: expected ${expected}, got ${response.status}`);
      }
      result.checks.incompleteInitialPacketClosed = await assertIdleConnectionClosed(gamePort, 'G');
      result.checks.emptyConnectionClosed = await assertIdleConnectionClosed(gamePort);
      // 强化输入之后再次确认正常游戏协议仍可用。
      await statusProbe('afterTransportChecks');
    }
    // 强制 GC 前后比较所有暂停计数之和，避免仅凭已有的非零值误判回调正常。
    // 这也覆盖 Forge JVM 通知线程中的计时器类加载问题。
    if (options['force-gc']) {
      const gcCount = text => samples(text).filter(line => line.startsWith('mc_jvm_gc_pause_seconds_count{'))
        .reduce((total, line) => total + Number(line.split(/\s+/).at(-1)), 0);
      const beforeGc = gcCount(await scrape());
      await command(path.join(javaHome, 'bin/jcmd'), [String(proc.child.pid), 'GC.run'], 'gc-command.log');
      await until(async () => {
        metrics = await scrape();
        return gcCount(metrics) > beforeGc;
      }, 'GC pause count increasing after explicit collection', 15000, proc);
      result.checks.gcPauseCounts = { before: beforeGc, after: gcCount(metrics) };
      await fs.writeFile(path.join(recordDir, 'metrics-gc.prom'), metrics);
      result.checks.gcPause = true;
    }
    const changeBoolean = async (key, enabled) => {
      if (!['entities', 'reuseMinecraftPort', 'enabled'].includes(key)) throw new Error('Unexpected config key');
      const current = await fs.readFile(configFile, 'utf8');
      const setting = new RegExp(`^(\\s*${key}\\s*=\\s*)(true|false)([^\\S\\r\\n]*)$`, 'm');
      if ((current.match(new RegExp(setting.source, 'gm')) ?? []).length !== 1) throw new Error(`Expected exactly one ${key} setting`);
      // NightConfig 3.6.4 会跳过合并的修改事件，因此只做一次原地写入，不先截断文件。
      // 用带空格的 true 与 false 保持长度，避免原地写入后留下旧文件尾部。
      const updated = current.replace(setting,
        (_, prefix, value, spacing) => `${prefix}${enabled ? 'true ' : 'false'}${spacing}`);
      const file = await fs.open(configFile, 'r+');
      try { await file.write(updated, 0, 'utf8'); }
      finally { await file.close(); }
    };
    // 重载失败也继续尝试正常停服并保存现场，让失败结果同时包含清理情况。
    let reloadError;
    try {
      await delay(2000);
      await changeBoolean('entities', false);
      await until(async () => {
        const text = await scrape(); return has(text, 'mc_tps') && has(text, 'mc_loaded_chunks') && !has(text, 'mc_entities');
      }, 'entities meter disabled through config reload', 30000, proc);
      result.checks.reloadOff = true;
      await statusProbe('reloadOff');
      await fs.writeFile(path.join(recordDir, 'metrics-off.prom'), await scrape());
      await delay(1500);
      await changeBoolean('entities', true);
      await until(async () => has(await scrape(), 'mc_entities'), 'entities meter restored through config reload', 30000, proc);
      result.checks.reloadOn = true;
      await statusProbe('reloadOn');
      await fs.writeFile(path.join(recordDir, 'metrics-on.prom'), await scrape());
      if (reuseMinecraftPort) {
        // 真正切换端口模式，不仅重载某个指标；游戏监听器必须在整个过程中继续提供 Status/Ping。
        await delay(1500);
        await changeBoolean('reuseMinecraftPort', false);
        await until(async () => has(await scrape(configuredMetricsPort), 'mc_entities')
          && !has(await scrape(gamePort), 'mc_tps'), 'switch to independent metrics port', 30000, proc);
        result.checks.minecraftStatus.dedicatedMode = await probeMinecraftStatus({ port: gamePort });
        result.checks.switchToDedicated = true;
        await fs.writeFile(path.join(recordDir, 'metrics-dedicated.prom'), await scrape(configuredMetricsPort));
        await delay(1500);
        await changeBoolean('reuseMinecraftPort', true);
        await until(async () => has(await scrape(), 'mc_entities') && !(await isOpen(configuredMetricsPort)),
          'switch back to Minecraft port', 30000, proc);
        await statusProbe('sharedModeRestored');
        result.checks.switchToShared = true;
        await delay(1500);
        await changeBoolean('enabled', false);
        await until(async () => !has(await scrape(), 'mc_tps') && !(await isOpen(configuredMetricsPort)),
          'disable all metrics listeners without stopping Minecraft', 30000, proc);
        await statusProbe('prometheusDisabled');
        result.checks.prometheusDisabled = true;
        await delay(1500);
        await changeBoolean('enabled', true);
        await until(async () => has(await scrape(), 'mc_entities'), 'restore shared metrics endpoint', 30000, proc);
        await statusProbe('prometheusRestored');
        result.checks.prometheusRestored = true;
      }
    } catch (error) {
      reloadError = error;
      result.reloadError = error.message;
      await fs.writeFile(path.join(recordDir, 'metrics-reload-failed.prom'), await scrape());
    }
    await delay(1500);
    proc.child.stdin.write('stop\n');
    await until(() => proc.child.exitCode !== null || proc.child.signalCode !== null, 'graceful stop', 45000);
    result.exit = await proc.done;
    if (result.exit.code !== 0) throw new Error(`Nonzero server exit: ${JSON.stringify(result.exit)}`);
    // 退出码为零还不够；同时检查游戏和监控端口，以发现残留监听器或后台资源。
    await until(async () => !(await isOpen(configuredMetricsPort)) && !(await isOpen(gamePort)), 'all configured listener ports closed', 10000);
    result.checks.gracefulStop = true;
    result.checks.portsClosed = true;
    if (reloadError) throw reloadError;
    // 请求成功不能掩盖 GC 回调等异步路径上的类加载错误，最终还须检查进程日志。
    const completedLog = await fs.readFile(path.join(recordDir, 'server.log'), 'utf8');
    if (/ClassNotFoundException:\s+live\.noumifuurinn\./.test(completedLog)) {
      throw new Error('Exporter-related classloader error in installed server log');
    }
    result.checks.noExporterClassloaderErrors = true;
    result.status = 'verified';
  } catch (error) {
    // 失败时先请求 Java 输出线程转储供诊断，随后由 finally 无条件清理受控进程。
    result.error = error.stack;
    for (const child of owned) {
      if (child.spawnfile.endsWith('/java') && child.exitCode === null && child.signalCode === null) {
        try { child.kill('SIGQUIT'); } catch {}
      }
    }
    if (owned.size) await delay(2000);
  } finally {
    // 等待日志与子进程全部结束后才记录最终结果，避免报告成功时仍留下活动服务器。
    // 保留非致命告警供人工复核；冒烟通过不代表日志完全无告警或真实整合包已验证。
    clearTimeout(watchdog);
    const remaining = [...owned];
    const forcedPids = remaining.filter(child => child.pid && child.exitCode === null && child.signalCode === null).map(child => child.pid);
    for (const child of remaining) kill(child);
    await Promise.all(remaining.map(child => child.finished));
    result.processCleanup = { forcedPids, remainingOwnedProcesses: owned.size, completed: owned.size === 0 };
    result.finishedAt = new Date().toISOString();
    result.timedOut = timedOut;
    result.interrupted = interrupted;
    try {
      const log = await fs.readFile(path.join(recordDir, 'server.log'), 'utf8');
      result.runtimeWarnings = [...new Set(log.split('\n').filter(line => /ERROR|ClassNotFoundException|Missing (?:metadata|data pack)|pack\.mcmeta|SLF4J\(W\)/.test(line)))].slice(0, 40);
      await fs.copyFile(path.join(serverDir, 'logs/debug.log'), path.join(recordDir, 'debug.log'));
    } catch {}
    await fs.writeFile(path.join(recordDir, 'result.json'), `${JSON.stringify(result, null, 2)}\n`);
    await lock.close(); await fs.unlink(path.join(base, 'lock'));
    console.log(JSON.stringify(result, null, 2));
  }
  return result;
}
async function main() {
  const args = process.argv.slice(2);
  // 同一次调用可指定多个目标，但显式 --jar 只能对应一个目标，防止错装版本。
  // timeout 是每个目标的总时间预算，包含下载、安装、运行和验证，不是单次 HTTP 超时。
  const options = { targets: [], timeout: 1200 };
  for (let i = 0; i < args.length; i++) {
    const key = args[i];
    if (key === '--target') options.targets.push(args[++i]);
    else if (['--eula-file', '--jar', '--timeout'].includes(key)) options[key.slice(2)] = args[++i];
    else if (['--all', '--install-only', '--skip-install', '--force-gc', '--reuse-minecraft-port'].includes(key)) options[key.slice(2)] = true;
    else throw new Error(`Unknown argument: ${key}`);
  }
  const matrix = JSON.parse(await fs.readFile(path.join(root, 'gradle/targets.json'), 'utf8'));
  if (options.all) options.targets = Object.keys(matrix);
  if (!options.targets.length || !options['eula-file']) {
    console.error('Usage: node tools/smoke-server.mjs --target forge-1.16.5 --eula-file run/eula.txt [--jar PATH] [--install-only | --skip-install] [--timeout SECONDS] [--force-gc] [--reuse-minecraft-port]\nUse --all instead of --target for the complete target JSON matrix.');
    process.exitCode = 2;
    return;
  }
  if (options.jar && options.targets.length !== 1) throw new Error('--jar requires exactly one target');
  if (!Number.isFinite(Number(options.timeout)) || Number(options.timeout) <= 0) throw new Error('Invalid timeout');
  for (const target of options.targets) if (!Object.hasOwn(matrix, target)) throw new Error(`Unknown target: ${target}`);
  // 只接受已有且无歧义的 eula=true；既不生成接受声明，也不把缺失值当作同意。
  const eula = await fs.readFile(path.resolve(options['eula-file']));
  const eulaSettings = eula.toString().split(/\r?\n/).filter(line => /^\s*eula\s*=/.test(line));
  if (eulaSettings.length !== 1 || !/^\s*eula\s*=\s*true\s*$/.test(eulaSettings[0])) {
    throw new Error('--eula-file must contain an existing explicit, unambiguous eula=true acceptance');
  }
  const onSignal = () => {
    interrupted = true;
    for (const child of children) kill(child);
    process.exitCode = 1;
  };
  for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, onSignal);
  try {
    // 单个目标失败仍保留后续目标的诊断机会，整次命令最终以非零状态表示存在失败。
    for (const target of options.targets) {
      if (interrupted) break;
      const result = await smoke(target, options, matrix, eula);
      if (result.status === 'failed') process.exitCode = 1;
    }
  } finally {
    for (const signal of ['SIGINT', 'SIGTERM']) process.removeListener(signal, onSignal);
  }
}
// 导入本地网络探测辅助函数时不读取 EULA、不安装服务端，也不启动 Java。
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) await main();
