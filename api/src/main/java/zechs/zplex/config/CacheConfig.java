package zechs.zplex.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import tools.jackson.databind.ObjectMapper;
import zechs.zplex.suggestions.model.SearchSuggestion;
import zechs.zplex.suggestions.model.Suggestion;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory redisConnectionFactory, ObjectMapper mapper) {
        return RedisCacheManager.builder(redisConnectionFactory)
                .withInitialCacheConfigurations(Map.of(
                        "suggestions", suggestionCache(mapper, Suggestion.class),
                        "searchSuggestions", suggestionCache(mapper, SearchSuggestion.class)))
                .disableCreateOnMissingCache()
                .build();
    }

    private static RedisCacheConfiguration suggestionCache(ObjectMapper mapper, Class<?> itemType) {
        var type = mapper.getTypeFactory().constructCollectionType(List.class, itemType);
        return RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("zplex:v2:")
                .entryTtl(Duration.ofHours(24))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                        new JacksonJsonRedisSerializer<>(mapper, type)));
    }
}