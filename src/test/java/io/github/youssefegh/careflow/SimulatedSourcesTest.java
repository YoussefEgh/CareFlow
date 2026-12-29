package io.github.youssefegh.careflow;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Verify fixture loading and retrieval against disposable MongoDB.
@Testcontainers
class SimulatedSourcesTest {
    @Container
    private static final MongoDBContainer mongoContainer = new MongoDBContainer(DockerImageName.parse("mongo:8.0"));
    private static MongoClient client;
    private static SimulatedSourcesService service;
    private static SimulatedDataInitializer initializer;
    private static MockMvc mvc;

    // Use an isolated MongoDB database to exercise persistence and the HTTP route together.
    @BeforeAll
    static void setUp() {
        client = MongoClients.create(mongoContainer.getReplicaSetUrl());
        var mongo = new MongoTemplate(client, "simulated_test");
        service = new SimulatedSourcesService(mongo);
        initializer = new SimulatedDataInitializer(mongo);
        mvc = MockMvcBuilders.standaloneSetup(new SimulatedSourcesController(service)).build();
    }

    // Release the client before the database container stops.
    @AfterAll
    static void close() {
        // Allow teardown after incomplete setup.
        if (client != null) client.close();
    }

    // Repeated initialization replaces only the deterministic synthetic source documents.
    @Test
    void initializesIdempotentlyAndRetrievesSeparateSources() throws Exception {
        // Seed the same records twice to exercise replacement.
        initializer.initialize();
        initializer.initialize();
        var result = service.findByNpi("1952557316");
        // Require one document per source and preserve simulation labels.
        assertEquals(1, result.ehr().size());
        assertEquals(1, result.payer().size());
        assertEquals(1, result.claims().size());
        assertTrue(result.ehr().getFirst().simulated());
        assertTrue(result.payer().getFirst().simulated());
        assertTrue(result.claims().getFirst().simulated());
        // Check source-specific values across both scenarios.
        assertEquals(2, result.ehr().getFirst().practices().size());
        assertEquals(2, result.ehr().getFirst().specialties().size());
        assertEquals(2, result.payer().getFirst().participatingPlans().size());
        assertEquals(120, result.claims().getFirst().serviceCount());
        assertEquals(1, service.findByNpi("1234567893").ehr().size());
        // Verify that the endpoint exposes all three simulated categories.
        mvc.perform(get("/api/providers/1952557316/simulated-sources"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ehr[0].simulated").value(true))
                .andExpect(jsonPath("$.payer[0].payer").value("Simulated Health Plan"))
                .andExpect(jsonPath("$.claims[0].serviceYear").value("2023"));
    }

    // Missing NPIs produce empty source lists, while malformed identifiers are rejected.
    @Test
    void handlesAbsentAndInvalidNpis() throws Exception {
        // Return empty collections for an unknown provider.
        mvc.perform(get("/api/providers/1111111111/simulated-sources"))
                .andExpect(status().isOk()).andExpect(content().json("{\"ehr\":[],\"payer\":[],\"claims\":[]}"));
        // Reject malformed identifiers before querying MongoDB.
        mvc.perform(get("/api/providers/not-an-npi/simulated-sources")).andExpect(status().isBadRequest());
    }
}
