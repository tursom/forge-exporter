package live.noumifuurinn.exporter;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.SelectableChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import org.eclipse.jetty.io.Connection;
import org.eclipse.jetty.io.EndPoint;
import org.eclipse.jetty.io.ManagedSelector;
import org.eclipse.jetty.io.SelectorManager;
import org.eclipse.jetty.io.SocketChannelEndPoint;
import org.eclipse.jetty.server.AbstractConnector;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.Server;

/**
 * 针对 Jetty 12.0.23 UnixDomainServerConnector 的资源所有权问题提供的内部连接器：
 * 上游实现停止时无条件删除路径，绑定失败时也未关闭通道；本类复用 Jetty 的选择器及 HTTP 协议处理，
 * 自行管理 Unix 绑定、监听通道和文件身份，不把已存在的路径当作可随意删除的陈旧 socket。
 * 文件身份检查与删除不是原子操作，Java 没有“比较身份并删除”的原语，因此父目录必须可信，
 * 不能把本类的检查视为抵御恶意目录替换的完整安全边界。
 */
final class OwnedUnixConnector extends AbstractConnector {
    private final Path path;
    private final SelectorManager selectors;
    // 接收线程需要看到生命周期线程发布或撤下的监听通道；文件身份由串行生命周期路径管理。
    private volatile ServerSocketChannel channel;
    // 仅在绑定成功且读到身份后取得删除依据；文件系统不提供 fileKey 时宁可保留路径。
    private Object socketKey;

    /**
     * 固定规范化的绝对路径，使用一个接收线程与一个选择器，并沿用服务器的执行器和调度器。
     * 选择器作为受管理组件随连接器启停；端点开闭同时通知 AbstractConnector，以纳入连接生命周期。
     */
    OwnedUnixConnector(Server server, Path path) {
        super(server, null, null, null, 1, new HttpConnectionFactory());
        this.path = path.toAbsolutePath().normalize();
        // 这里只适配 Unix SocketChannel 到 Jetty 的端点与默认 HTTP 连接工厂，不另写协议解析器。
        selectors = new SelectorManager(getExecutor(), getScheduler(), 1) {
            @Override
            protected EndPoint newEndPoint(SelectableChannel socket, ManagedSelector selector, SelectionKey key) {
                SocketChannelEndPoint endpoint = new SocketChannelEndPoint((SocketChannel) socket, selector, key, getScheduler());
                endpoint.setIdleTimeout(getIdleTimeout());
                return endpoint;
            }

            @Override
            public Connection newConnection(SelectableChannel socket, EndPoint endpoint, Object attachment)
                    throws IOException {
                return getDefaultConnectionFactory().newConnection(OwnedUnixConnector.this, endpoint);
            }

            @Override
            protected void endPointOpened(EndPoint endpoint) {
                super.endPointOpened(endpoint);
                onEndPointOpened(endpoint);
            }

            @Override
            protected void endPointClosed(EndPoint endpoint) {
                super.endPointClosed(endpoint);
                onEndPointClosed(endpoint);
            }
        };
        installBean(selectors, true);
    }

    /**
     * 先绑定监听通道并记录未跟随符号链接的文件身份，再启动选择器、接收线程等父类组件。
     * 这样后续组件启动失败时已有清理依据；即使 bind 本身失败，也会关闭此前打开的通道。
     * 若绑定后读取属性失败或 fileKey 为 null，无法证明路径归属，清理只关闭通道而不猜测删除。
     */
    @Override
    protected void doStart() throws Exception {
        try {
            channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
            // bind 拒绝已存在的普通文件、符号链接和套接字，绝不预先删除或尝试接管它们。
            channel.bind(UnixDomainSocketAddress.of(path), 128);
            socketKey = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
            super.doStart();
        } catch (Exception | Error failure) {
            try {
                closeTransport();
            } catch (Exception | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /** 先关闭监听并清理拥有的路径以结束接收，再由父类停止受管理组件；前者失败也执行后者。 */
    @Override
    protected void doStop() throws Exception {
        try {
            closeTransport();
        } finally {
            super.doStop();
        }
    }

    /**
     * Jetty 接收线程在阻塞监听通道上接收连接，再切换已接收通道为非阻塞交给选择器。
     * 使用局部引用避免字段在停服时清空导致空引用访问；与关闭竞争产生的 I/O 异常交给 Jetty 处理。
     * 配置或移交失败时仍由本方法关闭该客户端通道，不能把尚未接管的资源遗留给选择器。
     */
    @Override
    protected void accept(int acceptorID) throws IOException {
        ServerSocketChannel listening = channel;
        if (listening == null) {
            return;
        }
        SocketChannel accepted = listening.accept();
        try {
            accepted.configureBlocking(false);
            accepted.setOption(StandardSocketOptions.SO_RCVBUF, 8192);
            accepted.setOption(StandardSocketOptions.SO_SNDBUF, 8192);
            selectors.accept(accepted);
        } catch (RuntimeException | IOException | Error failure) {
            try {
                accepted.close();
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /** 暴露当前底层监听通道供 Jetty 及生命周期测试检查；成功清理后为 null。 */
    @Override
    public Object getTransport() {
        return channel;
    }

    /**
     * 正常停止和部分启动失败共用的清理入口，调用方需串行调用；重复成功清理不再操作路径。
     * 即使通道关闭失败仍检查文件：只删除类型为其他文件且 fileKey 与绑定时相同的条目，
     * 不跟随符号链接，也不删除运行期间替换到同名路径的新套接字或普通文件。
     * 路径已被外部移除视为完成；其他属性读取/删除错误向上传播，并保留身份供后续清理重试。
     * 身份不匹配时放弃当前路径的所有权，不追踪被移动到别处的旧 socket 文件。
     */
    void closeTransport() throws IOException {
        try {
            if (channel != null) {
                channel.close();
                channel = null;
            }
        } finally {
            if (socketKey != null) {
                try {
                    BasicFileAttributes current = Files.readAttributes(path, BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
                    if (current.isOther() && socketKey.equals(current.fileKey())) {
                        Files.delete(path);
                    }
                    socketKey = null;
                } catch (NoSuchFileException alreadyRemoved) {
                    socketKey = null;
                }
            }
        }
    }
}
