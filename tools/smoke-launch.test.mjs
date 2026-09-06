import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { serverArguments } from './smoke-launch.mjs';

const matrix = JSON.parse(readFileSync(new URL('../gradle/targets.json', import.meta.url), 'utf8'));
const affected = new Set(['neoforge-1.21.5', 'neoforge-1.21.6', 'neoforge-1.21.7']);
const serverDir = path.resolve('build/smoke test/server');

for (const [target, spec] of Object.entries(matrix)) {
  test(`${target} 的服务端参数保留启动方式和实际世界目录`, () => {
    const launch = Object.freeze(spec.legacyLifecycle ? ['-jar', 'forge.jar'] : ['@libraries/unix_args.txt']);
    const args = serverArguments(target, serverDir, launch);
    const base = ['-Xms256M', '-Xmx2G', ...launch, 'nogui'];
    if (affected.has(target)) {
      // 只验证绝对性不够：规范化掉末尾 /. 会触发该世代的世界目录字符串校验。
      assert.deepEqual(args, [...base, '--universe', `${serverDir}/.`]);
      assert.ok(path.isAbsolute(args.at(-1)));
      assert.ok(args.at(-1).endsWith('/.'));
      assert.equal(path.resolve(args.at(-1)), serverDir);
    } else {
      assert.deepEqual(args, base);
    }
  });
}

test('拒绝让相对 serverDir 再次进入已知有缺陷的写入路径', () => {
  assert.throws(() => serverArguments('neoforge-1.21.5', './server', []), /must be absolute/);
});
