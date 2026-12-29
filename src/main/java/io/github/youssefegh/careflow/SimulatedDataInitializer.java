package io.github.youssefegh.careflow;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.bson.Document;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

// Load explicitly enabled demonstration fixtures without coupling them to source retrieval.
@Component
public class SimulatedDataInitializer {
    private final MongoTemplate mongo;

    // Reuse the application's MongoDB connection.
    public SimulatedDataInitializer(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    // Replace only fixture-owned IDs so repeated initialization does not accumulate duplicates.
    public void initialize() throws IOException {
        // Load each collection from its own fixture resource.
        for (String source : List.of("ehr", "payer", "claims")) {
            // Decode the packaged JSON using its original encoding.
            String json = new ClassPathResource("simulated/" + source + ".json")
                    .getContentAsString(StandardCharsets.UTF_8);
            List<Document> documents = Document.parse(json).getList("documents", Document.class);
            // Apply every provider scenario in the fixture.
            for (Document document : documents) {
                // Use the document ID to replace an earlier seed.
                mongo.save(document, "simulated_" + source);
            }
        }
    }

    // Enable fixture initialization only when explicitly requested.
    @Bean
    @ConditionalOnProperty(name = "careflow.simulated-data.enabled", havingValue = "true")
    ApplicationRunner initializeSimulatedSources() {
        return args -> initialize();
    }
}
