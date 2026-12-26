package io.github.youssefegh.careflow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import javax.sql.DataSource;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "careflow.localSmoke", matches = "true")
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
		"spring.flyway.enabled=false",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.sql.init.mode=never"
})
class LocalDatabaseSmokeTest {

	@Autowired
	DataSource dataSource;

	@Autowired
	MongoTemplate mongoTemplate;

	@Autowired
	Environment environment;

	@Test
	void postgresAuthenticatesAsConfiguredUser() throws Exception {
		try (Connection connection = dataSource.getConnection();
				PreparedStatement statement = connection.prepareStatement("SELECT current_user = ?")) {
			statement.setString(1, environment.getRequiredProperty("spring.datasource.username"));
			try (ResultSet result = statement.executeQuery()) {
				assertTrue(result.next() && result.getBoolean(1), "PostgreSQL authenticated user does not match");
			}
		}
	}

	@Test
	void mongoAuthenticatesAsConfiguredUserAndCanReadDatabaseMetadata() {
		Document status = mongoTemplate.executeCommand(new Document("connectionStatus", 1));
		Document authInfo = status.get("authInfo", Document.class);
		List<Document> users = authInfo.getList("authenticatedUsers", Document.class);
		String expectedUser = environment.getRequiredProperty("spring.mongodb.username");
		assertTrue(users.stream().anyMatch(user -> expectedUser.equals(user.getString("user"))
				&& "admin".equals(user.getString("db"))), "MongoDB authenticated user does not match");
		mongoTemplate.getDb().listCollectionNames().first();
	}
}
