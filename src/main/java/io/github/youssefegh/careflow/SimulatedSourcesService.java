package io.github.youssefegh.careflow;

import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

// Retrieve demonstration records independently of fixture initialization.
@Service
public class SimulatedSourcesService {
    private final MongoTemplate mongo;

    // Use the configured MongoDB connection for all three collections.
    public SimulatedSourcesService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    // Keep each source's fields distinct and identify every document as simulated.
    public record Practice(String address, String city, String state, String phone) {}
    // Represent clinical directory specialties and practice sites.
    public record EhrRecord(@Id String id, String npi, boolean simulated, String providerName,
            List<String> specialties, List<Practice> practices, String ehrSystem) {}
    // Keep network participation with the payer directory entry.
    public record PayerRecord(@Id String id, String npi, boolean simulated, String providerName,
            String specialty, Practice directoryLocation, String payer, List<String> participatingPlans) {}
    // Describe historical service volume without patient identifiers.
    public record ClaimsRecord(@Id String id, String npi, boolean simulated, String billingName,
            String specialty, Practice serviceLocation, String serviceYear, String serviceCategory,
            int serviceCount) {}
    // Return source records separately for the requested NPI.
    public record Sources(List<EhrRecord> ehr, List<PayerRecord> payer, List<ClaimsRecord> claims) {}

    // Read the original source documents separately, without reconciling their differences.
    public Sources findByNpi(String npi) {
        Query query = Query.query(Criteria.where("npi").is(npi));
        return new Sources(mongo.find(query, EhrRecord.class, "simulated_ehr"),
                mongo.find(query, PayerRecord.class, "simulated_payer"),
                mongo.find(query, ClaimsRecord.class, "simulated_claims"));
    }

}
