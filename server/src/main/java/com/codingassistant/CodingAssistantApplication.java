package com.codingassistant;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@MapperScan("com.codingassistant.**.mapper")
@SpringBootApplication
public class CodingAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodingAssistantApplication.class, args);
    }
}
