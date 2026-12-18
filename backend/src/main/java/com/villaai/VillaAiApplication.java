package com.villaai;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling
@MapperScan(basePackages = "com.villaai", annotationClass = Mapper.class)
public class VillaAiApplication {
    public static void main(String[] args) {
        SpringApplication.run(VillaAiApplication.class, args);
    }
}
