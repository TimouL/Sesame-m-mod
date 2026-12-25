package io.github.aw1y2z.sesame.rpc.bridge;

import io.github.aw1y2z.sesame.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 给宿主的同步 RPC/MTOP 反射调用加总时限，避免后台链路挂起后无限占住模块线程。
 * 2026-12-25 照 Sesame-F v3.9.1 移植（账号简称方法名按 mod 适配）。
 */
public final class RpcCallTimeout {

    static final long TIMEOUT_MILLIS = 30_000L;
    private static final int MAX_THREADS = 32;
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    /** 不排队：超时返回后不允许迟到的请求再执行，避免重复提交非幂等业务。 */
    private static final ExecutorService EXECUTOR = new ThreadPoolExecutor(
            0, MAX_THREADS, 30L, TimeUnit.SECONDS, new SynchronousQueue<>(), new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "Sesame-RPC-" + THREAD_SEQ.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    });

    private RpcCallTimeout() {
    }

    /** 反射调用前先判空：Method 为 null（桥未加载成功）时直接抛可识别异常，绝不 invoke。 */
    public static Object invoke(Method method, Object target, Object... args) throws Exception {
        if (method == null) {
            throw new IllegalStateException("RpcCallTimeout: 目标 Method 为 null（RPC 桥未就绪），拒绝反射调用");
        }
        String accountLabel = Log.getThreadAccountLabel();
        return call(() -> {
            Log.bindThreadAccountLabel(accountLabel);
            try {
                return method.invoke(target, args);
            } finally {
                Log.unbindThreadAccountLabel();
            }
        }, TIMEOUT_MILLIS);
    }

    /** 带硬超时的任意阻塞调用：超时中断等待并取消任务，调用方收到 TimeoutException 而不是永久挂起。 */
    public static <T> T call(Callable<T> callable, long timeoutMillis) throws Exception {
        Future<T> future = EXECUTOR.submit(callable);
        try {
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw e;
        }
    }
}
