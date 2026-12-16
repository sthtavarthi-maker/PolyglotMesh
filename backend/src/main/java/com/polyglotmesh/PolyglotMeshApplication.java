package com.polyglotmesh;

import com.polyglotmesh.config.ExecutionProperties;
import com.polyglotmesh.config.GraalVmProperties;
import com.polyglotmesh.config.JwtProperties;
import com.polyglotmesh.config.NativeExecutionProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({
    GraalVmProperties.class,
    ExecutionProperties.class,
    NativeExecutionProperties.class,
    JwtProperties.class
})

public class PolyglotMeshApplication {

    public static void main(String[] args) {
        SpringApplication.run(PolyglotMeshApplication.class, args);
    }
}
