package com.coco8talk.dawnward.config;

import com.coco8talk.dawnward.common.cache.DetailCacheWrites;
import com.coco8talk.dawnward.common.cache.DetailCaches;
import com.coco8talk.dawnward.common.cache.DetailRedisCacheManager;
import com.coco8talk.dawnward.common.cache.QuestionCacheFence;
import com.coco8talk.dawnward.common.lock.DistributedLock;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.support.NullValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

@Configuration(proxyBeanMethods = false)
@EnableCaching
public class DetailCacheConfig {

    @Bean
    RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, DistributedLock lock,
                                   QuestionCacheFence fence, DetailCacheWrites writes) {
        return new DetailRedisCacheManager(RedisCacheWriter.nonLockingRedisCacheWriter(connectionFactory),
            cacheConfiguration(), lock, fence, writes);
    }

    private RedisCacheConfiguration cacheConfiguration() {
        ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .setPolymorphicTypeValidator(BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.coco8talk.dawnward.")
                .allowIfSubType("java.util.")
                .build());
        GenericJackson2JsonRedisSerializer serializer = GenericJackson2JsonRedisSerializer.builder()
            .objectMapper(mapper)
            .defaultTyping(true)
            .build();

        return RedisCacheConfiguration.defaultCacheConfig()
            .computePrefixWith(cacheName -> DetailCaches.PREFIX + cacheName + ":")
            .serializeValuesWith(SerializationPair.fromSerializer(serializer))
            .entryTtl((key, value) -> value == null || value == NullValue.INSTANCE
                ? Duration.ofSeconds(30)
                : Duration.ofSeconds(ThreadLocalRandom.current().nextInt(300, 361)));
    }
}
