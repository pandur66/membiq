package pt.layerone.membiq;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@ConfigurationPropertiesScan
@SpringBootApplication
public class MembiqApplication {

	public static void main(String[] args) {
		SpringApplication.run(MembiqApplication.class, args);
	}

}
