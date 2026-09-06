import net from 'node:net';
import { randomBytes } from 'node:crypto';
import { TextDecoder } from 'node:util';

export const MAX_PACKET_BYTES = 1024 * 1024;

/** Minecraft VarInt 是有符号 32 位整数，负协议号也必须编码为五字节。 */
export function encodeVarInt(value) {
  if (!Number.isInteger(value) || value < -2147483648 || value > 2147483647) {
    throw new Error('VarInt must be a signed 32-bit integer');
  }
  let remaining = value >>> 0;
  const bytes = [];
  do {
    const byte = remaining & 0x7f;
    remaining >>>= 7;
    bytes.push(byte | (remaining ? 0x80 : 0));
  } while (remaining);
  return Buffer.from(bytes);
}

function readVarInt(bytes, offset = 0) {
  let value = 0;
  for (let i = 0; i < 5; i++) {
    if (offset + i >= bytes.length) return null;
    const byte = bytes[offset + i];
    if (i === 4 && (byte & 0xf0)) throw new Error('Malformed VarInt: exceeds 32 bits');
    value |= (byte & 0x7f) << (7 * i);
    if (!(byte & 0x80)) return { value, size: i + 1 };
  }
  throw new Error('Malformed VarInt');
}

export function framePacket(payload) {
  if (!payload.length || payload.length > MAX_PACKET_BYTES) throw new Error('Invalid packet length');
  return Buffer.concat([encodeVarInt(payload.length), payload]);
}

/** 按帧消费分片或粘包；只在长度通过检查后分配内存，不积累无界 TCP 数据。 */
export function createPacketDecoder(onPacket) {
  let prefix = [];
  let packet;
  let filled = 0;
  return chunk => {
    let offset = 0;
    while (offset < chunk.length) {
      if (!packet) {
        prefix.push(chunk[offset++]);
        const length = readVarInt(prefix);
        if (!length) continue;
        if (length.value <= 0 || length.value > MAX_PACKET_BYTES) throw new Error('Invalid packet length');
        packet = Buffer.allocUnsafe(length.value);
        prefix = [];
        filled = 0;
      }
      const count = Math.min(packet.length - filled, chunk.length - offset);
      chunk.copy(packet, filled, offset, offset + count);
      filled += count;
      offset += count;
      if (filled === packet.length) {
        const complete = packet;
        packet = undefined;
        onPacket(complete);
      }
    }
  };
}

function parseStatus(packet) {
  const id = readVarInt(packet);
  if (!id || id.value !== 0) throw new Error('Expected Status packet id 0');
  const length = readVarInt(packet, id.size);
  if (!length || length.value < 0 || id.size + length.size + length.value !== packet.length) {
    throw new Error('Invalid Status JSON length');
  }
  const status = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(packet.subarray(id.size + length.size)));
  if (!status || typeof status !== 'object' || Array.isArray(status)
      || typeof status.version?.name !== 'string' || !Number.isInteger(status.version?.protocol)
      || !Number.isInteger(status.players?.max) || status.players.max < 0
      || !Number.isInteger(status.players?.online) || status.players.online < 0
      || !Object.hasOwn(status, 'description')
      || !(typeof status.description === 'string' || (status.description !== null && typeof status.description === 'object'))) {
    throw new Error('Status JSON must contain valid version, players and description');
  }
  return status;
}

/** 仅验证服务列表 Status/Ping，不执行 Login，也不需要账号或 Minecraft 客户端。 */
export async function probeMinecraftStatus({ host = '127.0.0.1', port, protocol = -1,
  timeoutMs = 5000, fragmented = false, fragmentDelayMs = 5 } = {}) {
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Invalid Minecraft port');
  if (!Number.isFinite(timeoutMs) || timeoutMs <= 0 || timeoutMs > 5000) throw new Error('Deadline must be within 5000ms');
  if (!Number.isFinite(fragmentDelayMs) || fragmentDelayMs < 0) throw new Error('Invalid fragment delay');
  const hostname = Buffer.from(host, 'utf8');
  if (!hostname.length || hostname.length > 255) throw new Error('Invalid handshake host length');
  const portBytes = Buffer.alloc(2);
  portBytes.writeUInt16BE(port);
  const handshake = framePacket(Buffer.concat([
    encodeVarInt(0), encodeVarInt(protocol), encodeVarInt(hostname.length), hostname, portBytes, encodeVarInt(1),
  ]));
  const initial = Buffer.concat([handshake, framePacket(encodeVarInt(0))]);
  const ping = randomBytes(8);
  const started = performance.now();
  return new Promise((resolve, reject) => {
    const socket = new net.Socket();
    let settled = false;
    let status;
    let pingStarted;
    let fragmentTimer;
    let outcome;
    // 截止时间覆盖连接、Status、Ping 整个流程，不因收到零碎数据而延长。
    const deadline = setTimeout(() => finish(new Error('Minecraft status deadline exceeded')), timeoutMs);
    function finish(error, value) {
      if (settled) return;
      settled = true;
      outcome = { error, value };
      clearTimeout(deadline);
      clearTimeout(fragmentTimer);
      socket.destroy();
    }
    socket.once('close', () => {
      if (!settled) finish(new Error('Minecraft socket closed before complete Status/Pong'));
      socket.removeAllListeners();
      if (outcome.error) reject(outcome.error);
      else resolve(outcome.value);
    });
    socket.on('error', error => finish(error));
    const decode = createPacketDecoder(packet => {
      if (settled) return;
      if (!status) {
        status = parseStatus(packet);
        pingStarted = performance.now();
        socket.write(framePacket(Buffer.concat([encodeVarInt(1), ping])));
      } else {
        const id = readVarInt(packet);
        if (!id || id.value !== 1 || packet.length !== id.size + 8
            || !packet.subarray(id.size).equals(ping)) throw new Error('Invalid Pong id, length or payload');
        finish(null, { version: status.version, players: status.players, description: status.description,
          protocol, pongVerified: true, fragmented, elapsedMs: performance.now() - started,
          pingMs: performance.now() - pingStarted });
      }
    });
    socket.on('data', chunk => {
      if (settled) return;
      try { decode(chunk); } catch (error) { finish(error); }
    });
    socket.once('connect', () => {
      socket.setNoDelay(true);
      if (!fragmented) { socket.write(initial); return; }
      // 手工分片主要覆盖首包识别；每次独立 write，避免一次性写入掩盖分类器问题。
      let offset = 0;
      const writeNext = () => {
        if (settled) return;
        socket.write(initial.subarray(offset, ++offset));
        if (offset < initial.length) fragmentTimer = setTimeout(writeNext, fragmentDelayMs);
      };
      writeNext();
    });
    socket.connect({ host, port });
  });
}
