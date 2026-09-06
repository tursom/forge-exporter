import assert from 'node:assert/strict';
import net from 'node:net';
import test from 'node:test';
import { createPacketDecoder, encodeVarInt, framePacket, MAX_PACKET_BYTES, probeMinecraftStatus } from './minecraft-status.mjs';
import { assertIdleConnectionClosed, fragmentedMetricsRequest, isOpen } from './smoke-server.mjs';

const status = { version: { name: 'Fixture 1.21', protocol: 767 }, players: { max: 20, online: 0 },
  description: { text: '本地协议测试 '.repeat(20) } };
const statusPacket = value => {
  const json = Buffer.from(typeof value === 'string' ? value : JSON.stringify(value));
  return framePacket(Buffer.concat([Buffer.from([0]), encodeVarInt(json.length), json]));
};

/** 每个测试拥有独立回环监听、连接与定时器，失败也不遗留 TCP 资源。 */
async function fixture(t, respond) {
  const sockets = new Set();
  const timers = new Set();
  const errors = [];
  let accepted = 0;
  let closed = 0;
  const schedule = (fn, ms) => {
    const timer = setTimeout(() => { timers.delete(timer); fn(); }, ms);
    timers.add(timer);
  };
  const server = net.createServer(socket => {
    accepted++;
    sockets.add(socket);
    socket.setNoDelay(true);
    socket.on('error', () => {});
    socket.once('close', () => { sockets.delete(socket); closed++; });
    try { respond(socket, schedule, server.address().port, errors); }
    catch (error) { errors.push(error); socket.destroy(); }
  });
  t.after(async () => {
    for (const timer of timers) clearTimeout(timer);
    for (const socket of sockets) socket.destroy();
    await new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
    assert.deepEqual(errors, []);
  });
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  return { port: server.address().port, async assertClientClosed() {
    const end = Date.now() + 1000;
    while (closed !== accepted && Date.now() < end) await new Promise(resolve => setTimeout(resolve, 5));
    assert.ok(accepted > 0);
    assert.equal(closed, accepted, '探测结束必须主动释放客户端连接');
  } };
}

function normalServer({ fragmented = false, pong = packet => framePacket(packet), response = statusPacket(status), onPacket } = {}) {
  return (socket, schedule, port, errors) => {
    let phase = 0;
    const send = bytes => {
      if (!fragmented) { socket.write(bytes); return; }
      let offset = 0;
      const next = () => {
        if (socket.destroyed) return;
        socket.write(bytes.subarray(offset, ++offset));
        if (offset < bytes.length) schedule(next, 1);
      };
      next();
    };
    const decode = createPacketDecoder(packet => {
      onPacket?.(packet, phase);
      if (phase === 0) {
        // 固定字节断言避免编码器与解码器犯同一种错误时互相掩盖。
        const portBytes = Buffer.alloc(2);
        portBytes.writeUInt16BE(port);
        assert.deepEqual(packet, Buffer.concat([
          Buffer.from('00ffffffff0f09', 'hex'), Buffer.from('127.0.0.1'), portBytes, Buffer.from([1]),
        ]));
      } else if (phase === 1) {
        assert.deepEqual(packet, Buffer.from([0]));
        send(response);
      } else if (phase === 2) {
        assert.equal(packet[0], 1);
        assert.equal(packet.length, 9);
        const reply = pong(packet);
        if (reply) send(reply);
      } else assert.fail('Unexpected client packet');
      phase++;
    });
    socket.on('data', chunk => {
      try { decode(chunk); } catch (error) { errors.push(error); socket.destroy(); }
    });
  };
}

test('VarInt 固定编码与边界', () => {
  for (const [value, hex] of [[0, '00'], [127, '7f'], [128, '8001'], [-1, 'ffffffff0f'],
    [2147483647, 'ffffffff07'], [-2147483648, '8080808008']]) {
    assert.equal(encodeVarInt(value).toString('hex'), hex);
  }
  for (const invalid of [1.5, NaN, 2147483648, -2147483649]) assert.throws(() => encodeVarInt(invalid), /VarInt/);
});

test('本地 TCP 粘包和分片解码，包括跨字节的帧长度', async t => {
  const packets = [Buffer.alloc(300, 7), Buffer.from([1, 2, 3])];
  const combined = Buffer.concat(packets.map(framePacket));
  const server = await fixture(t, (socket, schedule) => {
    socket.write(combined.subarray(0, 1));
    schedule(() => socket.end(combined.subarray(1)), 10);
  });
  const decoded = [];
  await new Promise((resolve, reject) => {
    const client = net.connect({ host: '127.0.0.1', port: server.port });
    const timer = setTimeout(() => client.destroy(new Error('Fixture deadline')), 1000);
    client.on('data', createPacketDecoder(packet => decoded.push(packet)));
    client.on('error', reject);
    client.on('close', () => { clearTimeout(timer); resolve(); });
  });
  assert.deepEqual(decoded, packets);
  await server.assertClientClosed();
});

test('解码器所有单处分片边界及连续粘包', () => {
  const packets = [Buffer.alloc(200, 42), Buffer.from([0]), Buffer.alloc(180, 21)];
  const bytes = Buffer.concat(packets.map(framePacket));
  for (let split = 0; split <= bytes.length; split++) {
    const actual = [];
    const decode = createPacketDecoder(packet => actual.push(packet));
    decode(bytes.subarray(0, split));
    decode(bytes.subarray(split));
    assert.deepEqual(actual, packets);
  }
});

for (const fragmented of [false, true]) {
  test(`Status/Ping 完整往返，服务端逐字节分片=${fragmented}`, async t => {
    const server = await fixture(t, normalServer({ fragmented }));
    const result = await probeMinecraftStatus({ port: server.port });
    assert.deepEqual(result.version, status.version);
    assert.deepEqual(result.players, status.players);
    assert.deepEqual(result.description, status.description);
    assert.equal(result.pongVerified, true);
    assert.equal(result.protocol, -1);
    assert.ok(result.pingMs >= 0);
    await server.assertClientClosed();
  });
}

test('客户端手工逐字节写入 Handshake 与 Status request', async t => {
  let packets = 0;
  const server = await fixture(t, normalServer({ onPacket: () => packets++ }));
  const result = await probeMinecraftStatus({ port: server.port, fragmented: true, fragmentDelayMs: 2 });
  assert.equal(result.fragmented, true);
  assert.equal(result.pongVerified, true);
  assert.equal(packets, 3);
  await server.assertClientClosed();
});

for (const [name, bytes, pattern] of [
  ['六字节 VarInt', Buffer.from('808080808000', 'hex'), /Malformed VarInt/],
  ['第五字节溢出', Buffer.from('8080808010', 'hex'), /Malformed VarInt/],
  ['超大 packet length', encodeVarInt(MAX_PACKET_BYTES + 1), /packet length/],
  ['负 packet length', encodeVarInt(-1), /packet length/],
  ['空 packet', Buffer.from([0]), /packet length/],
  ['错误 Status ID', framePacket(Buffer.from([2])), /Status packet id/],
  ['畸形 JSON 长度 VarInt', framePacket(Buffer.from('008080808080', 'hex')), /Malformed VarInt/],
  ['JSON 长度不匹配', framePacket(Buffer.from([0, 20, 123, 125])), /JSON length/],
  ['JSON 解析失败', statusPacket('{'), /JSON/],
  ['无效 UTF-8', framePacket(Buffer.from([0, 1, 255])), /encoded data/],
  ['缺少 version', statusPacket({ players: status.players, description: '' }), /version, players and description/],
  ['缺少 players', statusPacket({ version: status.version, description: '' }), /version, players and description/],
  ['缺少 description', statusPacket({ version: status.version, players: status.players }), /version, players and description/],
  ['description 为 null', statusPacket({ ...status, description: null }), /version, players and description/],
]) {
  test(`拒绝 ${name} 并释放 socket`, async t => {
    const server = await fixture(t, socket => { socket.on('data', () => {}); socket.write(bytes); });
    await assert.rejects(probeMinecraftStatus({ port: server.port }), pattern);
    await server.assertClientClosed();
  });
}

for (const [name, pong] of [
  ['payload 错误', packet => { const changed = Buffer.from(packet); changed[8] ^= 1; return framePacket(changed); }],
  ['ID 错误', packet => framePacket(Buffer.concat([Buffer.from([2]), packet.subarray(1)]))],
  ['long 长度错误', packet => framePacket(packet.subarray(0, 8))],
]) {
  test(`拒绝 Pong ${name}`, async t => {
    const server = await fixture(t, normalServer({ pong }));
    await assert.rejects(probeMinecraftStatus({ port: server.port }), /Invalid Pong/);
    await server.assertClientClosed();
  });
}

for (const [name, respond] of [
  ['Status 前静默', socket => socket.on('data', () => {})],
  ['收到 Status 后无 Pong', normalServer({ pong: () => null })],
  ['持续零碎字节不能刷新总截止时间', (socket, schedule) => {
    socket.on('data', () => {});
    socket.write(encodeVarInt(500));
    const trickle = () => { if (!socket.destroyed) { socket.write(Buffer.from([0])); schedule(trickle, 10); } };
    trickle();
  }],
]) {
  test(`5s 内可缩短的总截止时间：${name}`, async t => {
    const server = await fixture(t, respond);
    await assert.rejects(probeMinecraftStatus({ port: server.port, timeoutMs: 150 }), /deadline exceeded/);
    await server.assertClientClosed();
  });
}

for (const [name, bytes] of [['无响应', Buffer.alloc(0)], ['不完整 VarInt', Buffer.from([128])],
  ['不完整 packet', Buffer.from([10, 0, 1])]]) {
  test(`服务端提前关闭：${name}`, async t => {
    const server = await fixture(t, socket => { socket.on('data', () => {}); socket.end(bytes); });
    await assert.rejects(probeMinecraftStatus({ port: server.port }), /socket closed/);
    await server.assertClientClosed();
  });
}

test('连接拒绝也返回错误且不遗留 socket', async () => {
  const server = net.createServer();
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port;
  await new Promise(resolve => server.close(resolve));
  await assert.rejects(probeMinecraftStatus({ port }), { code: 'ECONNREFUSED' });
});

test('探测参数拒绝无效端口与超过 5s 的截止时间', async () => {
  await assert.rejects(probeMinecraftStatus({ port: 0 }), /port/);
  await assert.rejects(probeMinecraftStatus({ port: 25565, timeoutMs: 5001 }), /5000ms/);
});

test('允许恰好 1MiB 的帧，发送侧拒绝更大帧', () => {
  const packet = Buffer.alloc(MAX_PACKET_BYTES, 9);
  const decoded = [];
  createPacketDecoder(value => decoded.push(value))(framePacket(packet));
  assert.deepEqual(decoded, [packet]);
  assert.throws(() => framePacket(Buffer.alloc(MAX_PACKET_BYTES + 1)), /packet length/);
});

test('客户端碎片写入中途超时也清理 socket 与写入定时器', async t => {
  const server = await fixture(t, socket => socket.on('data', () => {}));
  await assert.rejects(probeMinecraftStatus({ port: server.port, fragmented: true, fragmentDelayMs: 100,
    timeoutMs: 50 }), /deadline exceeded/);
  await server.assertClientClosed();
});

for (const chunked of [false, true]) {
  test(`HTTP GET 前缀逐字节发送，标准解析器处理响应分片与 chunked=${chunked}`, async t => {
    const body = 'mc_tps{server="fixture"} 20\nmc_entities{server="fixture"} 1\n';
    let request = '';
    let responded = false;
    const server = await fixture(t, (socket, schedule) => {
      socket.on('data', chunk => {
        request += chunk.toString();
        if (responded || !request.endsWith('\r\n\r\n')) return;
        responded = true;
        const wireBody = chunked
          ? `${body.length.toString(16)}\r\n${body}\r\n0\r\n\r\n` : body;
        const header = chunked ? 'Transfer-Encoding: chunked' : `Content-Length: ${body.length}`;
        const response = Buffer.from(`HTTP/1.1 200 OK\r\n${header}\r\nConnection: close\r\n\r\n${wireBody}`);
        socket.write(response.subarray(0, 7));
        schedule(() => socket.end(response.subarray(7)), 10);
      });
    });
    const result = await fragmentedMetricsRequest(server.port);
    assert.match(request, /^GET \/metrics HTTP\/1\.1\r\n/);
    assert.equal(result.statusCode, 200);
    assert.equal(result.prefixWrites, 4);
    assert.equal(result.body, body);
    await server.assertClientClosed();
  });
}

test('HTTP 前缀未发完时对端关闭也会清理排队写入', async t => {
  const server = await fixture(t, socket => socket.once('data', () => socket.end()));
  await assert.rejects(fragmentedMetricsRequest(server.port));
  await server.assertClientClosed();
});

test('HTTP 不完整响应不得误判成功', async t => {
  const server = await fixture(t, socket => {
    let request = '';
    socket.on('data', chunk => {
      request += chunk;
      if (request.endsWith('\r\n\r\n')) socket.end('HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nshort');
    });
  });
  await assert.rejects(fragmentedMetricsRequest(server.port));
  await server.assertClientClosed();
});

test('HTTP 静默响应受 5s 截止时间约束且释放连接', async t => {
  const server = await fixture(t, socket => socket.on('data', () => {}));
  await assert.rejects(fragmentedMetricsRequest(server.port), /abort/i);
  await server.assertClientClosed();
});

for (const prefix of ['', 'G']) {
  test(`检测服务端主动关闭 ${JSON.stringify(prefix)} 首包连接`, async t => {
    let received = '';
    const server = await fixture(t, (socket, schedule) => {
      socket.on('data', chunk => { received += chunk; });
      schedule(() => socket.end(), 50);
    });
    const result = await assertIdleConnectionClosed(server.port, prefix);
    assert.equal(result.closedByServer, true);
    assert.equal(result.deadlineMs, 8000);
    assert.equal(received, prefix);
    await server.assertClientClosed();
  });
}

test('8s 客户端兜底超时不能冒充服务端关闭', async t => {
  const server = await fixture(t, socket => socket.on('data', () => {}));
  await assert.rejects(assertIdleConnectionClosed(server.port, 'G'), /within 8000ms/);
  await server.assertClientClosed();
});

test('不完整首包意外收到响应应失败并清理连接', async t => {
  const server = await fixture(t, socket => {
    socket.on('data', () => {});
    socket.write('unexpected');
  });
  await assert.rejects(assertIdleConnectionClosed(server.port, 'G'), /Unexpected response/);
  await server.assertClientClosed();
});

test('端口探测区分实际监听与 ECONNREFUSED，并关闭探测连接', async t => {
  const server = await fixture(t, socket => socket.on('data', () => {}));
  assert.equal(await isOpen(server.port), true);
  await server.assertClientClosed();
  const closedServer = net.createServer();
  await new Promise(resolve => closedServer.listen(0, '127.0.0.1', resolve));
  const closedPort = closedServer.address().port;
  await new Promise(resolve => closedServer.close(resolve));
  assert.equal(await isOpen(closedPort), false);
  await assert.rejects(assertIdleConnectionClosed(closedPort), { code: 'ECONNREFUSED' });
});
