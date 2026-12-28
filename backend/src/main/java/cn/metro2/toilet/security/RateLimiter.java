package cn.metro2.toilet.security;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内滑动窗口限流。单实例部署够用；多实例时应改由网关统一限流，
 * 这里不引入 Redis 依赖，避免为了一个功能增加一套运维。
 */
public class RateLimiter {
    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_KEYS = 20_000;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<String, Deque<Long>>();

    /** 返回 true 表示放行；nowMillis 由调用方传入，便于单元测试。 */
    public boolean tryAcquire(String key, int limit, long nowMillis) {
        if (limit <= 0) {
            return true;
        }
        Deque<Long> window = hits.get(key);
        if (window == null) {
            if (hits.size() > MAX_KEYS) {
                evictExpired(nowMillis);
                if (hits.size() > MAX_KEYS) {
                    hits.clear();
                }
            }
            window = new ArrayDeque<Long>();
            Deque<Long> existing = hits.putIfAbsent(key, window);
            if (existing != null) {
                window = existing;
            }
        }
        synchronized (window) {
            while (!window.isEmpty() && window.peekFirst() + WINDOW_MILLIS <= nowMillis) {
                window.pollFirst();
            }
            if (window.size() >= limit) {
                return false;
            }
            window.addLast(nowMillis);
            return true;
        }
    }

    public void reset(String key) {
        hits.remove(key);
    }

    private void evictExpired(long nowMillis) {
        Iterator<Map.Entry<String, Deque<Long>>> iterator = hits.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Deque<Long>> entry = iterator.next();
            Long last = entry.getValue().peekLast();
            if (last == null || last + WINDOW_MILLIS <= nowMillis) {
                iterator.remove();
            }
        }
    }
}
