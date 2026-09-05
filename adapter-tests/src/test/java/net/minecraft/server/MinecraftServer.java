package net.minecraft.server;

/**
 * ServerMonitor 测试使用的最小 MinecraftServer 替身，仅保留生产代码所需的任务调度入口。
 * 使用游戏类的全限定名以便无需加载任何版本的 Minecraft；不是某一版服务器的行为复刻。
 * execute 计数后在当前测试线程立即执行，因此可断言投递次数与重载效果，
 * 但不能验证跨线程可见性、真实任务排队或停止后尚未执行任务的竞争情形。
 */
public final class MinecraftServer {
    public int submissions;

    /** 同步执行以获得确定性的断言顺序，不创建服务器线程或异步任务队列。 */
    public void execute(Runnable task) {
        submissions++;
        task.run();
    }
}
