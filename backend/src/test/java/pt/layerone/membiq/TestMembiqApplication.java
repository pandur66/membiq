package pt.layerone.membiq;

import org.springframework.boot.SpringApplication;

public class TestMembiqApplication {

	public static void main(String[] args) {
		SpringApplication.from(MembiqApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
