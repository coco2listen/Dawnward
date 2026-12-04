package com.coco8talk.dawnward;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

public final class RedisTestSupport {

    private RedisTestSupport() {
    }

    public static ValueOperations<String, String> spyValueOperations(StringRedisTemplate redisSpy) {
        ValueOperations<String, String> values = spy(redisSpy.opsForValue());
        doReturn(values).when(redisSpy).opsForValue();
        return values;
    }
}
