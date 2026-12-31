package io.cloudscale.control;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;
import org.springframework.session.web.http.DefaultCookieSerializer;

@Configuration
@EnableRedisHttpSession
@ConditionalOnProperty("spring.data.redis.host")
class RedisSessions {
    @Bean LettuceConnectionFactory redis(@Value("${spring.data.redis.host}") String host,
                                         @Value("${spring.data.redis.port:6379}") int port) {
        return new LettuceConnectionFactory(host,port);
    }

    @Bean DefaultCookieSerializer cookie(@Value("${server.servlet.session.cookie.secure}") boolean secure) {
        var serializer=new DefaultCookieSerializer();
        serializer.setUseSecureCookie(secure);
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Strict");
        return serializer;
    }
}
