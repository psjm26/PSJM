package com.parroquia.sjm;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "supabase.key=sb_secret_test")
class SjmApplicationTests {

	@Test
	void contextLoads() {
	}

}
