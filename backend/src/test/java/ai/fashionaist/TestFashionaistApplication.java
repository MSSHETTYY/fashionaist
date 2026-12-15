package ai.fashionaist;

import org.springframework.boot.SpringApplication;

public class TestFashionaistApplication {

	public static void main(String[] args) {
		SpringApplication.from(FashionaistApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
