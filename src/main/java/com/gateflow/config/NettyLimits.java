package com.gateflow.config;

import io.netty.handler.timeout.WriteTimeoutHandler;
import org.springframework.boot.reactor.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

@Configuration(proxyBeanMethods = false)
class NettyLimits {

    @Bean
    WebServerFactoryCustomizer<NettyReactiveWebServerFactory> boundedWrites(GatewayConfig gateway) {
        long writeTimeout = gateway.limits().requestTimeout().toMillis();
        return factory -> factory.addServerCustomizers(server -> server
                .httpRequestDecoder(decoder -> decoder.allowDuplicateContentLengths(false))
                .doOnConnection(connection ->
                connection.addHandlerLast(new WriteTimeoutHandler(writeTimeout, TimeUnit.MILLISECONDS))));
    }
}
