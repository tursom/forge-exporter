// 这些测试只覆盖统一构建入口，不修改也不调用服务端 smoke 测试。
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { readFile } from 'node:fs/promises';
import { once } from 'node:events';
import { join } from 'node:path';
import test from 'node:test';
import { createLaunch, defaultTarget, projectRoot, runProcess, selectTarget } from './build.mjs';

const matrix = {
  [defaultTarget]: { java: 17 },
  'forge-1.17.1': { java: 16, gradleMajor: 8 },
  'neoforge-26.2': { java: 25, gradleMajor: 9 },
};

test('默认目标、核心和旧矩阵保留 Gradle 8，Java 16/25 不等于运行器版本', () => {
  assert.deepEqual(selectTarget([], matrix), { target: defaultTarget, gradleMajor: 8 });
  assert.deepEqual(selectTarget(['-Ptarget=core'], matrix), { target: 'core', gradleMajor: 8 });
  assert.equal(selectTarget(['-Ptarget=forge-1.17.1'], matrix).gradleMajor, 8);
  assert.equal(selectTarget(['-Ptarget=neoforge-26.2'], matrix).gradleMajor, 9);
});

test('所有项目属性写法、重复属性及任务参数边界', () => {
  for (const args of [
    ['-Ptarget=neoforge-26.2'], ['-P', 'target=neoforge-26.2'],
    ['--project-prop=target=neoforge-26.2'], ['--project-prop', 'target=neoforge-26.2'],
    ['-P=target=neoforge-26.2'],
  ]) assert.equal(selectTarget(args, matrix).gradleMajor, 9);
  assert.equal(selectTarget(['-Ptarget=core', '-Ptarget=neoforge-26.2'], matrix).gradleMajor, 9);
  assert.equal(selectTarget(['-Ptarget=core', '--', '-Ptarget=neoforge-26.2'], matrix).target, 'core');
  assert.throws(() => selectTarget(['-P'], matrix), /缺少项目属性/);
});

test('未知、空目标及原型属性不允许回落；无效 runner 明确报错', () => {
  for (const target of ['不存在', '', 'constructor', '__proto__', '../../other', 'core; exit 0']) {
    assert.throws(() => selectTarget([`-Ptarget=${target}`], matrix), /未知构建目标/);
  }
  assert.throws(() => selectTarget(['-Ptarget'], matrix), /未知构建目标/);
  assert.throws(() => selectTarget(['-Ptarget=bad'], { bad: { gradleMajor: 10 } }), /gradleMajor/);
  assert.throws(() => selectTarget(['-Ptarget=bad'], { bad: { gradleMajor: '9' } }), /gradleMajor/);
});

test('参数逐项转发、不调用 shell、优先 JDK 21，两个 wrapper 路径隔离', () => {
  const args = ['-Ptarget=neoforge-26.2', 'build', '--stacktrace', '-Ptext=a b; $(touch /tmp/不应执行)', '--', '--tests', 'a b'];
  const original = [...args];
  const launch = createLaunch(args, matrix, { JAVA_HOME_21_X64: '/jdk 21', JAVA_HOME: '/jdk25', OTHER: '保留' }, '/repo with spaces');
  assert.deepEqual(args, original);
  assert.equal(launch.options.shell, false);
  assert.equal(launch.options.env.JAVA_HOME, '/jdk 21');
  assert.equal(launch.options.env.OTHER, '保留');
  assert.equal(launch.command, join('/jdk 21', 'bin', process.platform === 'win32' ? 'java.exe' : 'java'));
  assert.equal(launch.wrapper, join('/repo with spaces', 'gradle/wrapper-modern/gradle-wrapper.jar'));
  assert.deepEqual(launch.args.slice(6), [...args.slice(0, 4), '-Ptarget=neoforge-26.2', ...args.slice(4)]);
  const legacy = createLaunch(['-Ptarget=core'], matrix, {});
  assert.equal(legacy.command, 'java');
  assert.equal(legacy.wrapper, join(projectRoot, 'gradle/wrapper/gradle-wrapper.jar'));
});

test('固定默认 target，避免环境属性导致运行器和 settings 目标不一致', () => {
  const launch = createLaunch(['help'], matrix, { ORG_GRADLE_PROJECT_target: 'neoforge-26.2' });
  assert.equal(launch.gradleMajor, 8);
  assert.equal(launch.args.at(-1), `-Ptarget=${defaultTarget}`);
});

test('真实子进程的非零退出码和启动错误完整返回', async () => {
  assert.deepEqual(await runProcess(process.execPath, ['-e', 'process.exit(37)'], { stdio: 'ignore', shell: false }), { code: 37, signal: null });
  await assert.rejects(runProcess('/不存在的构建运行器', [], { stdio: 'ignore', shell: false }), /ENOENT/);
});

test('子进程被信号终止时返回信号，不伪装成成功退出', { skip: process.platform === 'win32' }, async () => {
  assert.deepEqual(await runProcess(process.execPath, ['-e', "process.kill(process.pid, 'SIGTERM')"], { stdio: 'ignore', shell: false }), { code: null, signal: 'SIGTERM' });
});

test('入口收到 SIGTERM 后转发，并等待子进程退出', { skip: process.platform === 'win32', timeout: 10000 }, async () => {
  const moduleUrl = new URL('./build.mjs', import.meta.url).href;
  const script = `
    import { runProcess } from ${JSON.stringify(moduleUrl)};
    const result = await runProcess(process.execPath, ['-e', 'console.log("已启动"); setInterval(() => {}, 1000)'], { stdio: 'inherit', shell: false });
    if (result.signal) process.kill(process.pid, result.signal);
    else process.exitCode = result.code;
  `;
  const child = spawn(process.execPath, ['--input-type=module', '-e', script], { stdio: ['ignore', 'pipe', 'pipe'] });
  try {
    const closed = once(child, 'close');
    await once(child.stdout, 'data');
    child.kill('SIGTERM');
    assert.deepEqual(await closed, [null, 'SIGTERM']);
  } finally {
    if (child.exitCode === null && child.signalCode === null) child.kill('SIGKILL');
  }
});

test('未知目标在无 Java 的环境中仍先报目标错误，不触发网络', async () => {
  const child = spawn(process.execPath, [join(projectRoot, 'tools/build.mjs'), '-Ptarget=肯定不存在'], {
    env: { ...process.env, JAVA_HOME_21_X64: '/不存在', JAVA_HOME: '/不存在' }, stdio: ['ignore', 'pipe', 'pipe'],
  });
  let stderr = '';
  child.stderr.on('data', chunk => { stderr += chunk; });
  assert.deepEqual(await once(child, 'close'), [1, null]);
  assert.match(stderr, /未知构建目标/);
  assert.doesNotMatch(stderr, /无法启动 JDK/);
});

test('标准 wrapper 保留 Gradle 8.13，现代配置固定版本与官方校验和', async () => {
  const legacy = await readFile(join(projectRoot, 'gradle/wrapper/gradle-wrapper.properties'), 'utf8');
  const modern = await readFile(join(projectRoot, 'gradle/wrapper-modern/gradle-wrapper.properties'), 'utf8');
  assert.match(legacy, /gradle-8\.13-bin\.zip/);
  assert.match(modern, /gradle-9\.2\.1-bin\.zip/);
  assert.match(modern, /distributionSha256Sum=72f44c9f8ebcb1af43838f45ee5c4aa9c5444898b3468ab3f4af7b6076c5bc3f/);
  assert.deepEqual(await readFile(join(projectRoot, 'gradle/wrapper-modern/gradle-wrapper.jar')),
    await readFile(join(projectRoot, 'gradle/wrapper/gradle-wrapper.jar')));
});
