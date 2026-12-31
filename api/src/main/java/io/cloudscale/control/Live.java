package io.cloudscale.control;

import java.util.Set;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.*;
import org.springframework.messaging.simp.config.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

record Ingested(String tenant, String namespace, String workloadId) {}

@Configuration
@Profile("api")
@EnableWebSocketMessageBroker
class Live implements WebSocketMessageBrokerConfigurer {
    @Override public void registerStompEndpoints(StompEndpointRegistry registry) {
        var session=new HttpSessionHandshakeInterceptor(Set.of("email"));
        session.setCreateSession(false);
        registry.addEndpoint("/api/v1/live").addInterceptors(session);
    }

    @Override public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue");
    }

    @Override public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override public Message<?> preSend(Message<?> message,MessageChannel channel) {
                var frame=MessageHeaderAccessor.getAccessor(message,StompHeaderAccessor.class);
                if(frame==null || frame.getCommand()==null) return message;
                switch(frame.getCommand()) {
                    case CONNECT, STOMP -> {
                        if(frame.getSessionAttributes()==null ||
                           !(frame.getSessionAttributes().get("email") instanceof String email)) throw Access.denied();
                        frame.setUser(()->email);
                    }
                    case SUBSCRIBE -> {
                        if(frame.getUser()==null || !"/user/queue/telemetry".equals(frame.getDestination()))
                            throw Access.denied();
                    }
                    case UNSUBSCRIBE, DISCONNECT -> { }
                    default -> throw Access.denied();
                }
                return message;
            }
        });
    }
}

@Component
@Profile("api")
class Publisher {
    private final SimpMessagingTemplate broker;
    private final JdbcTemplate db;
    Publisher(SimpMessagingTemplate broker,JdbcTemplate db) { this.broker=broker; this.db=db; }

    @TransactionalEventListener
    void publish(Ingested event) {
        for(String email: db.queryForList("SELECT email FROM member WHERE tenant=? AND (scope='*' OR scope=?)",
            String.class,event.tenant(),event.namespace())) {
            broker.convertAndSendToUser(email,"/queue/telemetry",event.workloadId());
        }
    }
}
