import path from 'node:path';

/** 构造实际传给服务端 Java 的参数；独立于安装和进程管理，便于验证路径兼容边界。 */
export function serverArguments(target, serverDir, launch) {
  if (!path.isAbsolute(serverDir)) throw new Error('Smoke server directory must be absolute');
  // 这三个固定目标使用 NightConfig 3.8.2，相对世界配置的原子写入会重复拼接父目录。
  // 绝对路径避免该库缺陷；保留 /. 才能同时通过该世代 Main 的字符串路径校验。
  // 不能改用 path.join/resolve 拼后缀；它们会去掉点。实际世界及配置均不改变。
  // 库级红例、有无 exporter 对照与实服证据见 docs/nightconfig-expansion-diagnosis.md。
  const universe = ['neoforge-1.21.5', 'neoforge-1.21.6', 'neoforge-1.21.7'].includes(target)
    ? ['--universe', `${serverDir}/.`]
    : [];
  return ['-Xms256M', '-Xmx2G', ...launch, 'nogui', ...universe];
}
