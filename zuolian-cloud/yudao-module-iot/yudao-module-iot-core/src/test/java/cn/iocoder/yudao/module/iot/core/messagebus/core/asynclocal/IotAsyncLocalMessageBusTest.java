package cn.iocoder.yudao.module.iot.core.messagebus.core.asynclocal;

import cn.iocoder.yudao.module.iot.core.messagebus.core.IotMessageSubscriber;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link IotAsyncLocalMessageBus} 的单元测试
 *
 * 纯 Java 组件，不依赖 Spring 上下文；start()/stop() 手动驱动生命周期。
 *
 * @author 芋道源码
 */
@Slf4j
class IotAsyncLocalMessageBusTest {

    private IotAsyncLocalMessageBus messageBus;

    @BeforeEach
    public void setUp() {
        messageBus = new IotAsyncLocalMessageBus();
        messageBus.start();
    }

    @AfterEach
    public void tearDown() {
        messageBus.stop();
    }

    private IotMessageSubscriber<String> subscriber(String topic, String group, Consumer<String> onMessage) {
        return new IotMessageSubscriber<>() {

            @Override
            public String getTopic() {
                return topic;
            }

            @Override
            public String getGroup() {
                return group;
            }

            @Override
            public void onMessage(String message) {
                onMessage.accept(message);
            }

        };
    }

    /**
     * U1：post 后订阅者在独立线程异步收到，post 立即返回
     */
    @Test
    public void testPostDispatchesAsync() throws InterruptedException {
        // 准备
        String topic = "test-topic";
        String testMessage = "Hello Async Local Message Bus!";
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger received = new AtomicInteger(0);
        messageBus.register(subscriber(topic, "group1", message -> {
            assertEquals(testMessage, message);
            received.incrementAndGet();
            latch.countDown();
        }));

        // 发送消息：post 应立即返回
        long start = System.currentTimeMillis();
        messageBus.post(topic, testMessage);
        long cost = System.currentTimeMillis() - start;
        assertTrue(cost < 100, "post 应立即返回，实际耗时（" + cost + "ms）");

        // 等待异步分发完成（最多等待 10 秒）
        assertTrue(latch.await(10, TimeUnit.SECONDS), "消息处理超时");
        assertEquals(1, received.get());
    }

    /**
     * U2：订阅者 A 抛异常，不影响订阅者 B 收到，也不影响后续消息
     */
    @Test
    public void testSubscriberExceptionIsolation() throws InterruptedException {
        // 准备：一个总是抛异常的订阅者 + 一个正常订阅者
        String topic = "test-topic";
        CountDownLatch latch = new CountDownLatch(2);
        AtomicInteger goodCount = new AtomicInteger(0);
        messageBus.register(subscriber(topic, "bad-group", message -> {
            throw new IllegalStateException("模拟消费异常");
        }));
        messageBus.register(subscriber(topic, "good-group", message -> {
            goodCount.incrementAndGet();
            latch.countDown();
        }));

        // 发送 2 条消息：正常订阅者应全部收到
        messageBus.post(topic, "message-1");
        messageBus.post(topic, "message-2");

        assertTrue(latch.await(10, TimeUnit.SECONDS), "消息处理超时");
        assertEquals(2, goodCount.get(), "异常订阅者不应影响正常订阅者");
    }

    /**
     * U3：慢消费者 + 队列容量 2 → 满后 post 丢弃并计数，不抛异常不阻塞
     */
    @Test
    public void testQueueFullDropsWithoutBlocking() throws InterruptedException {
        // 准备：容量 2 的总线上挂一个慢消费者
        IotAsyncLocalMessageBus smallBus = new IotAsyncLocalMessageBus(2);
        smallBus.start();
        try {
            String topic = "test-topic";
            CountDownLatch first = new CountDownLatch(1);
            smallBus.register(subscriber(topic, "slow-group", message -> {
                first.countDown();
                try {
                    Thread.sleep(300); // 模拟慢消费者，让队列有机会堆满
                } catch (InterruptedException ignored) {
                }
            }));

            // 发送 5 条消息：队列容量 2 + 在途 1 条，至少 2 条触发丢弃
            long start = System.currentTimeMillis();
            for (int i = 0; i < 5; i++) {
                smallBus.post(topic, "message-" + i);
            }
            long cost = System.currentTimeMillis() - start;
            assertTrue(cost < 100, "post 不应阻塞，实际耗时（" + cost + "ms）");

            // 首条消息应被正常消费
            assertTrue(first.await(10, TimeUnit.SECONDS), "首条消息处理超时");
            // 队列满应有丢弃计数
            assertTrue(smallBus.getDroppedCount().get() >= 1, "队列满应有丢弃计数，实际（"
                    + smallBus.getDroppedCount().get() + "）");
        } finally {
            smallBus.stop();
        }
    }

}
