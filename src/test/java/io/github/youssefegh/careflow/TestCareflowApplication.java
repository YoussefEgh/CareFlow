package io.github.youssefegh.careflow;

import org.springframework.boot.SpringApplication;

public class TestCareflowApplication {

	public static void main(String[] args) {
		SpringApplication.from(CareflowApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
