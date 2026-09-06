// Node 18+ 统一入口：只负责选定运行器，下载、校验、解压和缓存锁仍由标准 Gradle Wrapper 完成。
// 示例：node tools/build.mjs -Ptarget=neoforge-26.2 build --stacktrace
import { spawn, spawnSync } from 'node:child_process';
import { readFile } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const projectRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
export const defaultTarget = 'forge-1.20.1';

// 只识别 target 项目属性，不拆分或重新拼接其他参数；同 Gradle 一样，重复属性以最后一个为准。
// -- 后属于任务参数，不能据此切换运行器。四种常用 -P/--project-prop 写法均支持。
export function selectTarget(args, matrix) {
  let target = defaultTarget;
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg === '--') break;
    let property;
    if (arg === '-P' || arg === '--project-prop') {
      property = args[++i];
      if (property === undefined) throw new Error(`${arg} 后缺少项目属性。`);
    } else if (arg.startsWith('--project-prop=')) {
      property = arg.slice('--project-prop='.length);
    } else if (arg.startsWith('-P')) {
      property = arg.slice(arg.startsWith('-P=') ? 3 : 2);
    }
    if (property === 'target') target = '';
    else if (property?.startsWith('target=')) target = property.slice('target='.length);
  }
  if (target !== 'core' && !Object.hasOwn(matrix, target)) {
    throw new Error(`未知构建目标 '${target}'。请选择 core 或：${Object.keys(matrix).join(', ')}`);
  }
  const gradleMajor = target === 'core' ? 8 : (matrix[target].gradleMajor ?? 8);
  if (![8, 9].includes(gradleMajor)) {
    throw new Error(`目标 '${target}' 的 gradleMajor 必须为数字 8 或 9，实际为 ${gradleMajor}。`);
  }
  return { target, gradleMajor };
}

export function createLaunch(args, matrix, env = process.env, root = projectRoot) {
  const { target, gradleMajor } = selectTarget(args, matrix);
  // setup-java 的最后一个 JDK 为 21；本机可显式设置 JAVA_HOME_21_X64，避免误用游戏 JDK 25。
  const javaHome = env.JAVA_HOME_21_X64 || env.JAVA_HOME;
  const command = javaHome ? join(javaHome, 'bin', process.platform === 'win32' ? 'java.exe' : 'java') : 'java';
  // WrapperMain 从自身 JAR 的父目录读取同名 properties。现代目录内是原标准 JAR 的字节相同副本，
  // 随仓库提供，避免启动时写文件造成并行竞争或只读检出失败；下载逻辑仍完全复用官方实现。
  const wrapper = join(root, 'gradle', gradleMajor === 9 ? 'wrapper-modern' : 'wrapper', 'gradle-wrapper.jar');
  const forwarded = [...args];
  // 显式固定本次选择，防止用户目录 gradle.properties 或环境中的 target 令 settings 与入口选出不同目标。
  // 原始参数全部原样保留，新增属性必须放在 -- 之前，否则会成为任务参数。
  const endOfOptions = forwarded.indexOf('--');
  forwarded.splice(endOfOptions < 0 ? forwarded.length : endOfOptions, 0, `-Ptarget=${target}`);
  return {
    target, gradleMajor, wrapper, command,
    args: ['-Xmx64m', '-Xms64m', '-Dorg.gradle.appname=gradlew', '-classpath', wrapper,
      'org.gradle.wrapper.GradleWrapperMain', ...forwarded],
    options: { cwd: root, env: { ...env, ...(javaHome ? { JAVA_HOME: javaHome } : {}) }, stdio: 'inherit', shell: false },
  };
}

// 不使用 shell，也不自行解析 JAVA_OPTS/GRADLE_OPTS 的 shell 引号。
// JVM 选项可用标准 JDK_JAVA_OPTIONS/JAVA_TOOL_OPTIONS；守护进程选项仍用 org.gradle.jvmargs。
// 保留子进程退出状态；收到可转发信号时先交给 wrapper，等它退出后再结束入口。
export function runProcess(command, args, options) {
  return new Promise((resolveResult, reject) => {
    const child = spawn(command, args, options);
    const handlers = new Map(['SIGINT', 'SIGTERM', 'SIGHUP'].map(signal => [signal, () => child.kill(signal)]));
    const cleanup = () => {
      for (const [signal, handler] of handlers) process.removeListener(signal, handler);
    };
    for (const [signal, handler] of handlers) process.on(signal, handler);
    child.once('error', error => { cleanup(); reject(error); });
    child.once('close', (code, signal) => { cleanup(); resolveResult({ code, signal }); });
  });
}

export async function main(args = process.argv.slice(2)) {
  if (Number(process.versions.node.split('.')[0]) < 18) throw new Error('统一构建入口需要 Node.js 18 或更新版本。');
  const matrix = JSON.parse(await readFile(join(projectRoot, 'gradle/targets.json'), 'utf8'));
  // 先验证目标再启动任何 Java 进程，拼写错误不触发 wrapper 下载。
  const launch = createLaunch(args, matrix);
  const version = spawnSync(launch.command, ['-version'], { env: launch.options.env, encoding: 'utf8', shell: false });
  if (version.error) throw new Error(`无法启动 JDK 21：${version.error.message}。请设置 JAVA_HOME_21_X64。`);
  if (version.status !== 0 || !/version "21(?:[.\-"])/.test(`${version.stdout}\n${version.stderr}`)) {
    throw new Error('统一构建入口使用 JDK 21 运行 Gradle。请设置 JAVA_HOME_21_X64；游戏所需 JDK 由工具链单独选择。');
  }
  return runProcess(launch.command, launch.args, launch.options);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().then(({ code, signal }) => {
    if (signal) process.kill(process.pid, signal);
    else process.exitCode = code ?? 1;
  }).catch(error => {
    console.error(`构建入口：${error.message}`);
    process.exitCode = 1;
  });
}
