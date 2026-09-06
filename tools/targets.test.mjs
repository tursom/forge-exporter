// 矩阵是构建、CI 和装服验证的共同输入，先检查结构与已知版本分界，再交给真实编译验证。
// 这些离线测试不证明上游坐标可下载，也不能替代逐版本启动和指标抓取。
import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const matrix = JSON.parse(readFileSync(join(root, 'gradle/targets.json'), 'utf8'));

// 只接受正式游戏版本的数字格式；加载器的 beta 后缀单独保留在 loaderVersion 中。
function gameVersion(value) {
  assert.match(value, /^\d+\.\d+(?:\.\d+)?$/);
  const [major, minor, patch = 0] = value.split('.').map(Number);
  return { major, minor, patch };
}

test('保留首批八个目标，不因扩大矩阵移除已有支持', () => {
  for (const name of ['forge-1.16.5', 'forge-1.18.2', 'forge-1.19.2', 'forge-1.20.1',
    'neoforge-1.20.4', 'neoforge-1.21.1', 'neoforge-1.21.8', 'neoforge-1.21.11']) {
    assert.ok(Object.hasOwn(matrix, name), name);
  }
});

for (const [name, target] of Object.entries(matrix)) {
  test(`${name} 的版本、工具链、加载器状态和源码路径一致`, () => {
    const { major, minor, patch } = gameVersion(target.minecraftVersion);
    const forge = target.loader === 'forge';
    assert.equal(name, `${forge ? 'forge' : 'neoforge'}-${target.minecraftVersion}`);
    assert.ok(['forge', 'neogradle', 'moddev'].includes(target.loader));
    assert.ok([8, 16, 17, 21, 25].includes(target.java));
    assert.ok([8, 9].includes(target.gradleMajor));
    assert.ok(Number.isInteger(target.loaderMajor) && target.loaderMajor > 0);
    assert.ok(['stable', 'beta'].includes(target.loaderChannel));
    assert.equal(target.loaderChannel, target.loaderVersion.endsWith('-beta') ? 'beta' : 'stable');

    // 沿用已确定的加载器分界：1.20.1 及以前为 Forge，从 1.20.2 起为 NeoForge。
    const oldGame = major === 1 && (minor < 20 || (minor === 20 && patch <= 1));
    assert.equal(forge, oldGame);
    if (major === 1 && minor === 16) assert.ok(patch >= 5, '最低游戏版本为 1.16.5');
    if (forge) {
      assert.match(target.loaderVersion, /^\d+\.\d+\.\d+$/);
      assert.ok(Number.isInteger(target.dataPackFormat) && target.dataPackFormat > 0);
      assert.ok(Number.isInteger(target.resourcePackFormat) && target.resourcePackFormat > 0);
      const keyStyle = ['forge-1.19.4', 'forge-1.20', 'forge-1.20.1'].includes(name) ? 'enum' : 'legacy';
      assert.equal(target.packFormatKeyStyle ?? 'legacy', keyStyle, '资源包字段必须匹配 ForgeHooks 的实际读取规则');
    } else {
      const prefix = major === 1 ? `${minor}.${patch}.` : `${major}.${minor}.${patch}.`;
      assert.ok(target.loaderVersion.startsWith(prefix), 'NeoForge 坐标必须对应所选游戏版本');
    }

    // Java 16 的旧 Forge 不能带入要求 Java 17 的 Jetty；26.x 则必须切换 Gradle 9。
    const expectedJava = major >= 26 ? 25 : minor === 16 ? 8 : minor === 17 ? 16
      : minor >= 21 || (minor === 20 && patch >= 5) ? 21 : 17;
    assert.equal(target.java, expectedJava);
    assert.equal(target.gradleMajor, target.java >= 25 ? 9 : 8);
    assert.ok(!(target.gradleMajor === 9 && forge), 'ForgeGradle 6 不能运行在 Gradle 9 上');

    const entrypoint = target.entrypointTemplate ?? target.template;
    const resources = target.resourceTemplate ?? target.template;
    const sampling = target.samplingTemplate ?? 'sampling';
    const metadata = target.template === 'neoforge' ? 'neoforge.mods.toml' : 'mods.toml';
    for (const file of [
      `adapters/templates/${entrypoint}/live/noumifuurinn/ForgeExporter.java`,
      `adapters/templates/${sampling}/live/noumifuurinn/MinecraftSnapshots.java`,
      `adapters/versioned/${target.sourceVariant}/live/noumifuurinn/WorldIdentity.java`,
      `adapters/transport/${target.java >= 17 ? 'jetty' : 'jdk'}/live/noumifuurinn/MetricsTransport.java`,
      `adapters/network/java/live/noumifuurinn/MinecraftPortAccess.java`,
      `adapters/access/${forge ? (target.legacyLifecycle ? 'forge-legacy' : 'forge') : 'neoforge'}.cfg`,
      `adapters/resources/${resources}/META-INF/${metadata}`,
    ]) assert.ok(existsSync(join(root, file)), file);
  });
}

test('旧 NeoForge 发布物缺少 ModDev 能力时保留 NeoGradle', () => {
  for (const name of ['neoforge-1.20.2', 'neoforge-1.20.3', 'neoforge-1.20.5']) {
    assert.equal(matrix[name].loader, 'neogradle');
  }
  assert.equal(matrix['neoforge-1.20.4'].loader, 'moddev');
  assert.equal(matrix['neoforge-1.20.6'].loader, 'moddev');
});

test('已知接口变化必须选中对应的适配策略', () => {
  const legacy = matrix['forge-1.17.1'];
  assert.equal(legacy.sourceVariant, 'classic-file');
  assert.equal(legacy.lifecyclePackage, 'net.minecraftforge.fmlserverevents');
  assert.equal(legacy.startedEvent, 'FMLServerStartedEvent');
  for (const name of ['forge-1.17.1', 'forge-1.18', 'forge-1.18.1', 'forge-1.18.2']) {
    assert.equal(matrix[name].playerAccessor, 'getPlayer');
  }
  for (const name of ['neoforge-1.20.2', 'neoforge-1.20.3']) {
    assert.equal(matrix[name].resourceTemplate, 'neoforge-early');
    assert.equal(matrix[name].loaderMajor, 1);
  }
  for (const [name, target] of Object.entries(matrix)) {
    if (target.loader !== 'forge' && target.loaderMajor >= 9) {
      assert.equal(target.resourceTemplate, 'neoforge-modern', name);
    }
  }
  for (const name of ['neoforge-1.21.9', 'neoforge-1.21.10']) {
    assert.equal(matrix[name].sourceVariant, 'classic');
  }
  for (const name of ['neoforge-1.21.11', 'neoforge-26.1', 'neoforge-26.1.1', 'neoforge-26.1.2', 'neoforge-26.2']) {
    assert.equal(matrix[name].sourceVariant, 'identifier');
  }
});
