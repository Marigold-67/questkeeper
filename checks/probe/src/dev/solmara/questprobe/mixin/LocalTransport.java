package dev.solmara.questprobe.mixin;

import io.netty.channel.DefaultEventLoopGroup;
import net.minecraft.server.network.ServerConnectionListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.InetAddress;
import java.util.function.Supplier;

@Mixin(ServerConnectionListener.class)
abstract class LocalTransport {
    @Inject(method = "startTcpServerListener", at = @At("HEAD"), cancellable = true)
    private void skipTcpOnlyWhenRequested(InetAddress address, int port, CallbackInfo callback) {
        if (Boolean.getBoolean("questprobe.noTcp")) {
            callback.cancel();
        }
    }

    @Redirect(method = "startMemoryChannel",
            at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
    private Object memoryEventLoop(Supplier<?> fallback) {
        return new DefaultEventLoopGroup(2, runnable -> {
            Thread thread = new Thread(runnable, "Questkeeper test memory transport");
            thread.setDaemon(true);
            return thread;
        });
    }
}
