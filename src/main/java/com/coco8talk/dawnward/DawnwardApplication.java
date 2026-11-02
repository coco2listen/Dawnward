package com.coco8talk.dawnward;


import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;

/**
 * @author coco8talk
 */
@SpringBootApplication
@EnableConfigurationProperties
@MapperScan({
    "com.coco8talk.dawnward.user.internal.persistence",
    "com.coco8talk.dawnward.question.internal.persistence",
    "com.coco8talk.dawnward.question.internal.bank.persistence",
    "com.coco8talk.dawnward.interaction.internal.persistence",
    "com.coco8talk.dawnward.payment.internal.persistence"
})
@EnableRedisHttpSession(maxInactiveIntervalInSeconds = 86400)
@Slf4j
@EnableAspectJAutoProxy(proxyTargetClass = true, exposeProxy = true)
public class DawnwardApplication {
    
    public static void main(String[] args) {
        ConfigurableEnvironment env = SpringApplication.run(DawnwardApplication.class, args)
                .getEnvironment();
        
        log.info("""
                        
                        ----------------------------------------------------------
                        \t\
                        Application: '{}' is running Success!\s
                        \t\
                        Local URL: \thttp://localhost:{}
                        \t\
                        Document:\thttp://localhost:{}/api/doc.html
                        ----------------------------------------------------------""",
                env.getProperty("spring.application.name"),
                env.getProperty("server.port"),
                env.getProperty("server.port"));
    }
    
}
