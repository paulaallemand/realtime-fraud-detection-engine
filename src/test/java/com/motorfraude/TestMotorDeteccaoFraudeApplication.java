package com.motorfraude;

import org.springframework.boot.SpringApplication;

public class TestMotorDeteccaoFraudeApplication {

	public static void main(String[] args) {
		SpringApplication.from(MotorDeteccaoFraudeApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
