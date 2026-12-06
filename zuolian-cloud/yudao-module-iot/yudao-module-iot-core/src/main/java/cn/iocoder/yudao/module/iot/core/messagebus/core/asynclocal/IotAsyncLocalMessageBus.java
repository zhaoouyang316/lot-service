package cn.iocoder.yudao.module.iot.core.messagebus.core.asynclocal;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.module.iot.core.messagebus.core.IotMessageBus;
import cn.iocoder.yudao.module.iot.core.messagebus.core.IotMessageSubscriber;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * [IOT-DEPLOY] 本地异步的 {@link IotMessageBus} 实现类：post 仅入内存有界队列，由独立单线程分发，
 * 保证慢订阅者（TDengine 入库、规则引擎）不阻塞调用线程（三方采集的实时发布路径）。
 * 仅适用于单机场景：无持久化、无 ack、无重投，进程重启丢弃在途消息，队列满丢弃新消息并计数。
 * 与 {@link cn.iocoder.yudao.module.iot.core.messagebus.core.local.IotLocalMessageBus} 的差别——
 * 后者在 post 调用线程内同步执行订阅者。
 *
 * @author 芋道源码
 */
@Slf4j
public class IotAsyncLocalMessageBus implements IotMessageBus {

    /**
     * 订阅者映射表
     *
     * Key: topic
     */
    private final Map<String, List<IotMessageSubscriber<?>>> subscribers = new HashMap<>();

    /**
     * 消息队列：有界；队列满时丢弃新消息，保证 post 不阻塞调用线程
     */
    private final BlockingQueue<Envelope> queue;

    /**
     * 累计丢弃的消息数量，用于可观测
     */
    @Getter
    private final AtomicLong droppedCount = new AtomicLong(0);

    /**
     * 分发线程：单线程，保证同一 topic 的消息按投递顺序分发
     */
    private Thread dispatchThread;

    private volatile boolean running;

    public IotAsyncLocalMessageBus() {
        this(8192);
    }

    public IotAsyncLocalMessageBus(int queueCapacity) {
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
    }

    @Override
    public void post(String topic, Object message) {
        // 入队失败（队列已满）时丢弃新消息，不阻塞调用线程
        if (!queue.offer(new Envelope(topic, message))) {
            long dropped = droppedCount.incrementAndGet();
            log.warn("[post][topic({}) message({}) 队列已满，丢弃消息，累计丢弃({}) 条]", topic, message, dropped);
        }
    }

    @Override
    public void register(IotMessageSubscriber<?> subscriber) {
        String topic = subscriber.getTopic();
        List<IotMessageSubscriber<?>> topicSubscribers = subscribers.computeIfAbsent(topic, k -> new ArrayList<>());
        topicSubscribers.add(subscriber);
        log.info("[register][topic({}/{}) 注册消费者({})成功]",
                topic, subscriber.getGroup(), subscriber.getClass().getName());
    }

    @PostConstruct
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        dispatchThread = new Thread(this::dispatch, "iot-async-local-message-bus");
        dispatchThread.setDaemon(true);
        dispatchThread.start();
        log.info("[start][IoT 异步本地消息总线已启动，队列容量({})]", queue.size() + queue.remainingCapacity());
    }

    @PreDestroy
    public synchronized void stop() {
        running = false;
        if (dispatchThread == null) {
            return;
        }
        // 尽力消费已入队的消息，最多等待 2 秒；不承诺崩溃重放
        try {
            dispatchThread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        dispatchThread = null;
        log.info("[stop][IoT 异步本地消息总线已停止，剩余未消费({}) 条，累计丢弃({}) 条]",
                queue.size(), droppedCount.get());
    }

    private void dispatch() {
        // 停机后继续消费队列中已入队的消息（尽力 drain）
        while (running || !queue.isEmpty()) {
            try {
                Envelope envelope = queue.poll(200, TimeUnit.MILLISECONDS);
                if (envelope == null) {
                    continue;
                }
                dispatch0(envelope);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (!running) {
                    break; // 停机时被中断，尽快退出
                }
            } catch (Throwable ex) {
                // 分发异常不能停掉分发线程
                log.error("[dispatch][分发消息异常]", ex);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void dispatch0(Envelope envelope) {
        List<IotMessageSubscriber<?>> topicSubscribers = subscribers.get(envelope.topic());
        if (CollUtil.isEmpty(topicSubscribers)) {
            return;
        }
        for (IotMessageSubscriber subscriber : topicSubscribers) {
            try {
                subscriber.onMessage(envelope.message());
            } catch (Exception ex) {
                log.error("[onMessage][topic({}/{}) message({}) 消费者({}) 处理异常]",
                        subscriber.getTopic(), subscriber.getGroup(), envelope.message(), subscriber.getClass().getName(), ex);
            }
        }
    }

    private record Envelope(String topic, Object message) {}

}
