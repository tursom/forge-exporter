package live.noumifuurinn;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import live.noumifuurinn.exporter.MetricsEndpoint;
import live.noumifuurinn.exporter.MinecraftPortMetricsEndpoint;
import net.minecraft.server.MinecraftServer;

/**
 * 将游戏拥有的 TCP 监听器交给复用端点借用，不创建、重绑或关闭游戏监听器。
 * channels 的可见性由目标专用 Access Transformer 在开发与正式环境中同时开放，
 * 访问依旧是编译期类型检查，不通过反射猜测混淆字段，也不修改 final/list 所有权。
 */
final class MinecraftPortAccess {
    private MinecraftPortAccess() {}

    /** 在 ServerStarted 或服务器线程重载时复制监听器列表；排除单机内存通道。 */
    static MetricsEndpoint create(MinecraftServer server) {
        if (!server.isDedicatedServer()) {
            throw new IllegalStateException("复用 Minecraft 端口仅支持专用服务端");
        }
        List<ChannelFuture> futures = server.getConnection().channels;
        List<Channel> listeners = new ArrayList<>();
        synchronized (futures) {
            for (ChannelFuture future : futures) {
                Channel channel = future.channel();
                if (channel.isActive() && channel.localAddress() instanceof InetSocketAddress) {
                    listeners.add(channel);
                }
            }
        }
        if (listeners.isEmpty()) {
            throw new IllegalStateException("未找到活动的 Minecraft TCP 监听器，无法启用端口复用");
        }
        return new MinecraftPortMetricsEndpoint(listeners);
    }
}
